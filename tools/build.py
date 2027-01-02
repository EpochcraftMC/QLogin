"""Build one pinned Minecraft/loader combination. Python 3.10+, JDK 25."""
import argparse
import hashlib
import json
import os
import re
import shutil
import subprocess
from zipfile import ZIP_DEFLATED, ZipFile, ZipInfo

import forge
import mixins
from prepare import INDEX, ROOT, JAVAC, JAVA_HOME, digest, libraries, prepare, resolve, version

RELEASE = (ROOT / 'VERSION').read_text().strip()
PKG = 'epochcraft/cn/qlogin'
FML_MIXINS = json.loads((ROOT / 'tools/fml-mixins.json').read_text(encoding='utf-8'))


def java_level(mc):
    v = version(mc)
    if v >= (26,):
        return 25
    if v >= (1,20,5):
        return 21
    if v >= (1,18):
        return 17
    return 16 if v >= (1,17) else 8


def mixin_target(mc, loader):
    """Use the compatibility levels exposed by this loader's own Mixin jar."""
    game_java = java_level(mc)
    if loader not in ('forge', 'neoforge'):
        return resolve('deps/mixin.jar'), game_java
    jar = resolve(FML_MIXINS[INDEX[mc][loader]])
    fields = subprocess.check_output([JAVA_HOME / 'javap', '-classpath', jar,
        'org.spongepowered.asm.mixin.MixinEnvironment$CompatibilityLevel'])
    supported = {int(n) for n in re.findall(rb'\bJAVA_(\d+);', fields)}
    # The game can require a newer JVM than Mixin can declare, e.g. Forge
    # 1.20.6 ships 0.8.5 and Forge 26.x ships 0.8.7. Target a supported LTS.
    for level in (25, 21, 17, 16, 8):
        if level <= game_java and level in supported:
            print(f'{jar.name}: game Java {game_java}, QLogin JAVA_{level}')
            return jar, level
    raise ValueError(f'No supported Mixin compatibility level in {jar.name}')


def json_bytes(obj):
    return (json.dumps(obj, ensure_ascii=False, indent=2) + '\n').encode()


def metadata(mc, loader, entry, mixin_names, bytecode):
    files = {}
    v = version(mc)
    manifest = ['Manifest-Version: 1.0','Implementation-Title: QLogin','Implementation-Version: '+RELEASE]
    desc = f'Server-side login and registration for Minecraft {mc} ({loader})'
    if mixin_names:
        files['qlogin.mixins.json'] = json_bytes({
            'required': True, 'package': 'epochcraft.cn.qlogin.mixin', 'minVersion':'0.8',
            'compatibilityLevel': 'JAVA_' + str(bytecode),
            'server': sorted(mixin_names), 'injectors': {'defaultRequire': 1}
        })
    if loader in ('fabric','quilt'):
        files['fabric.mod.json'] = json_bytes({
            'schemaVersion': 1, 'id':'qlogin', 'name':'QLogin', 'version':RELEASE, 'description':desc,
            'authors':['aqing'], 'license':'MIT', 'environment':'server',
            'entrypoints':{'main':['epochcraft.cn.qlogin.LoginMod']}, 'mixins':['qlogin.mixins.json'],
            'depends': {'minecraft': '='+mc, 'java':'>='+str(java_level(mc)), 'fabricloader':'>=0.14.0'}
        })
        if loader == 'quilt':
            files['quilt.mod.json'] = json_bytes({
                'schema_version':1,
                'quilt_loader':{'group':'epochcraft.cn', 'id':'qlogin', 'version':RELEASE,
                    'metadata':{'name':'QLogin','description':desc,'license':'MIT','contributors':{'aqing':'Owner'}},
                    'intermediate_mappings':'net.fabricmc:intermediary',
                    'depends':[{'id':'minecraft','versions':'='+mc},{'id':'quilt_loader','versions':'>=0.20.0'}]},
                'mixin':'qlogin.mixins.json','minecraft':{'environment':'dedicated_server'}
            })
            # The native Quilt descriptor loads the mixins directly.
            del files['fabric.mod.json']
    elif v < (1,13):
        files['mcmod.info'] = json_bytes([{'modid':'qlogin','name':'QLogin','version':RELEASE,
                                           'mcversion':mc,'description':desc,'authorList':['aqing']}])
    else:
        if loader == 'forge' and v < (1, 17):
            # These Forge versions register every mod as a pack, including server-only
            # mods. Forge 32.0.108 cannot enumerate packs with missing metadata.
            pack_format = 4 if v < (1, 15) else 5 if v < (1, 16, 2) else 6
            files['pack.mcmeta'] = json_bytes({'pack': {'description': 'QLogin', 'pack_format': pack_format}})
        neo = loader == 'neoforge' and v >= (1,20,2)
        new_toml = neo and v >= (1,20,5)
        key = 'META-INF/neoforge.mods.toml' if new_toml else 'META-INF/mods.toml'
        fml = '1' if neo else entry.split('-')[1].split('.')[0]
        if mixin_names and not new_toml:
            manifest.append('MixinConfigs: qlogin.mixins.json')
        mixin_section = '\n[[mixins]]\nconfig="qlogin.mixins.json"\n' if new_toml else ''
        display_test = 'displayTest="IGNORE_ALL_VERSION"\n' if v >= (1,18) else ''
        requirement = 'type="required"' if new_toml else 'mandatory=true'
        files[key] = f'''modLoader="javafml"
loaderVersion="[{fml},)"
license="MIT"
[[mods]]
modId="qlogin"
version="{RELEASE}"
displayName="QLogin"
authors="aqing"
{display_test}description="{desc}"
{mixin_section}
[[dependencies.qlogin]]
modId="minecraft"
{requirement}
versionRange="[{mc}]"
ordering="NONE"
side="SERVER"
'''.encode()
    files['META-INF/MANIFEST.MF'] = ('\r\n'.join(manifest)+'\r\n\r\n').encode()
    return files


def entrypoint(loader, mc):
    header='package epochcraft.cn.qlogin;\n'
    if loader in ('fabric','quilt'):
        return header + '''public final class LoginMod implements net.fabricmc.api.ModInitializer {
    @Override public void onInitialize() {
        System.out.println("[QLogin] Server authentication loaded");
    }
}
'''
    package = 'neoforged' if loader == 'neoforge' and version(mc) >= (1,20,2) else 'minecraftforge'
    return header + '@net.'+package+'.fml.common.Mod("qlogin")\npublic final class LoginMod {}\n'


def put(z, name, data):
    info = ZipInfo(name, (2026, 1, 1, 0, 0, 0))
    info.create_system = 3
    info.external_attr = 0o100644 << 16
    z.writestr(info,data,compress_type=ZIP_DEFLATED,compresslevel=5)


def build(mc, loader):
    entry = INDEX[mc][loader]
    mapped = prepare(mc, loader)
    output = ROOT / 'build' / f'{mc}-{loader}'
    classes = output / 'classes'
    if classes.exists():
        shutil.rmtree(classes)
    classes.mkdir(parents=True)
    sources = sorted(file for module in ('core', 'adapters/shared', 'adapters/mod')
                     for file in (ROOT / module / 'src/main/java').rglob('*.java'))
    legacy = loader == 'forge' and version(mc) < (1,17)
    adapters = {} if legacy else mixins.generate(mapped,mc,loader)
    main = forge.generate(mc,RELEASE) if legacy else entrypoint(loader,mc)
    for name, text in {'LoginMod':main, **adapters}.items():
        path = output / (name+'.java')
        path.write_text(text,encoding='utf-8')
        sources.append(path)
    bcrypt = [resolve('deps/bcrypt-0.10.2.jar'), resolve('deps/bytes-1.5.0.jar')]
    bc = resolve('deps/bcprov-1.87.jar')
    libs = [mapped / 'server.jar', resolve('deps/gson.jar'), bc, *bcrypt]
    libs += [resolve(key) for key in libraries(mc,loader)]
    bytecode = java_level(mc)
    if not legacy:
        mixin, bytecode = mixin_target(mc, loader)
        libs.append(mixin)
    libs.extend(p for p in mapped.glob('*.jar') if p.name not in ('server.jar','vanilla.jar'))
    subprocess.run([JAVAC,'-J-XX:ActiveProcessorCount=2','-J-Duser.language=en','-encoding','UTF-8',
                    '-proc:none','-Xlint:-options','--release',str(bytecode), '-cp',
                    os.pathsep.join(map(str,libs)), '-d', classes, *sources],check=True)
    subprocess.run([JAVA_HOME / 'java', '-XX:ActiveProcessorCount=2', '-cp', resolve('deps/tiny.jar'),
                    ROOT / 'tools/ArgonClasses.java', bc, classes], check=True)
    files = metadata(mc, loader, entry, adapters.keys(), bytecode)
    for root in (classes, ROOT / 'core/src/main/resources'):
        for path in root.rglob('*'):
            if path.is_file():
                files[path.relative_to(root).as_posix()] = path.read_bytes().replace(b'\r\n', b'\n') if path.suffix in ('.json', '.md', '.txt') else path.read_bytes()
    files['META-INF/LICENSE-QLogin'] = (ROOT / 'LICENSE').read_bytes().replace(b'\r\n', b'\n')
    for library in bcrypt:
        with ZipFile(library) as jar:
            for name in jar.namelist():
                if name.startswith(('at/favre/lib/', 'META-INF/maven/at.favre.lib/')) and not name.endswith('/'):
                    files[name] = jar.read(name)
    sqlite = resolve('deps/sqlite-3.55.0.0.jar')
    if loader == 'quilt' and version(mc)[:2] == (1, 17):
        asm = resolve('deps/tiny.jar')
        subprocess.run([JAVA_HOME / 'java', '-XX:ActiveProcessorCount=2', '-cp', asm,
                        ROOT / 'tools/DriverLogging.java', sqlite, output], check=True)
        for path in (output / 'org/sqlite/util').glob('LoggerFactory*.class'):
            files[path.relative_to(output).as_posix()] = path.read_bytes()
        files['META-INF/QLogin-sqlite-logging.txt'] = (
            b"QLogin relocates sqlite-jdbc's optional SLF4J references for Quilt 1.17.x.\n"
            b"The JDBC driver uses its built-in JDK logging implementation.\n")
    dist = ROOT / 'dist'
    dist.mkdir(exist_ok=True)
    result = dist / f'QLogin-{RELEASE}-{loader}-{mc}.jar'
    with ZipFile(result,'w') as z, ZipFile(sqlite) as driver:
        for name in sorted(files, key=lambda n:(n!='META-INF/MANIFEST.MF',n)):
            put(z,name,files[name])
        for name in sorted(driver.namelist()):
            if name in files or name.endswith('/') or not name.startswith(('org/sqlite/','META-INF/services/java.sql.Driver','META-INF/maven/org.xerial/')):
                continue
            put(z,name,driver.read(name))
    with ZipFile(result) as z:
        assert z.testzip() is None
        assert len(z.namelist())==len(set(z.namelist()))
        for name in [PKG+'/LoginMod.class',PKG+'/Gate.class',PKG+'/Accounts.class',PKG+'/ModGate.class',
                     PKG+'/api/QLoginApi.class',PKG+'/api/LoginEvent.class','org/sqlite/JDBC.class',
                     'qlogin/zh_cn.json','qlogin/en_us.json',*files]:
            assert name in z.namelist(),name
        assert not any(n.startswith(('net/minecraft/', 'com/mojang/')) for n in z.namelist())
        # Compare class and resource contents even if the OS zlib versions differ.
        contents = hashlib.sha256()
        for name in sorted(z.namelist()):
            contents.update(name.encode() + b'\0' + hashlib.sha256(z.read(name)).digest())
        print("CONTENTS",result.name,contents.hexdigest(),flush=True)
    print('PASS',result.name, digest(result), flush=True)
    return result


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('minecraft', choices=INDEX.keys())
    parser.add_argument('loader', choices=['fabric','quilt','forge','neoforge'])
    args = parser.parse_args()
    if args.loader not in INDEX[args.minecraft]:
        parser.error('No matching loader artifact for this version.')
    build(args.minecraft,args.loader)
