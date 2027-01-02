"""Check local Markdown targets and point source-only links at the build commit in offline copies."""
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import tempfile
from urllib.parse import unquote, urlsplit

ROOT = Path(__file__).resolve().parents[1]
REFERENCE = Path('core/src/main/resources/qlogin/CONFIG.md')
GUIDES = ['README.md', 'MODRINTH.md', 'SECURITY.md', 'CHANGELOG.md', str(REFERENCE)]
LINK = re.compile(r'\]\(([^)\s]+)\)')


def pages():
    for name in GUIDES:
        yield ROOT / name
    yield from sorted((ROOT / 'docs').rglob('*.md'))


def anchors(page):
    for line in page.read_text(encoding='utf-8').splitlines():
        if re.match(r'^#{1,6} ', line):
            yield re.sub(r'[^\w -]', '', line.lstrip('# ').strip().lower()).replace(' ', '-')


def link_target(page, url):
    relative = urlsplit(url)
    if relative.scheme or relative.netloc:
        return None
    path = (page.parent / unquote(relative.path)).resolve() if relative.path else page
    if not path.is_relative_to(ROOT) or not path.exists():
        raise ValueError(f'{page.relative_to(ROOT)}: missing link {url}')
    if relative.fragment and path.suffix == '.md' and unquote(relative.fragment) not in anchors(path):
        raise ValueError(f'{page.relative_to(ROOT)}: missing heading {url}')
    return path


def package_guides(payload, repository, commit):
    guide_files = set(pages())
    for page in sorted(guide_files):
        def replacement(match):
            url = match[1]
            target = link_target(page, url)
            if target is None:
                return match[0]
            rel = target.relative_to(ROOT)
            if (payload / rel).is_file() or target in guide_files:
                return match[0]
            kind = '/tree/' if target.is_dir() else '/blob/'
            ref = repository + kind + commit + '/' + rel.as_posix()
            fragment = urlsplit(url).fragment
            return '](' + ref + ('#' + fragment if fragment else '') + ')'
        dest = payload / page.relative_to(ROOT)
        dest.parent.mkdir(parents=True, exist_ok=True)
        dest.write_text(LINK.sub(replacement, page.read_text(encoding='utf-8')), encoding='utf-8')


def snippets(page, language):
    fence = chr(96) * 3
    return re.findall(fence + language + r'\n(.*?)\n\s*' + fence, page.read_text(encoding='utf-8'), re.S)


def examples(jar):
    from prepare import JAVAC, LOCK, resolve
    service, listener, mod = snippets(ROOT / 'docs/api.md', 'java')
    welcome, subscription = snippets(ROOT / 'docs/zh-CN/developer.md', 'java')
    imports = 'import java.util.UUID;\nimport epochcraft.cn.qlogin.api.QLoginApi;\n'
    classpath = [jar]
    if jar.name.startswith('QLogin-Paper-'):
        LOCK['spigot/1.12.2.jar'] = json.loads((ROOT / 'paper/api.json').read_text())['1.12.2']
        classpath.append(resolve('spigot/1.12.2.jar'))
        sources = {
            'Welcome': welcome,
            'PaperService': imports + 'import org.bukkit.plugin.java.JavaPlugin;\n'
                'public final class PaperService extends JavaPlugin { public void onEnable() {\n' + service + '\n}}',
            'PaperEvents': imports + 'import org.bukkit.event.*;\nimport epochcraft.cn.qlogin.api.LoginEvent;\n'
                'import epochcraft.cn.qlogin.paper.QLoginLoginEvent;\n'
                'public final class PaperEvents implements Listener {\n' + listener + '\n}',
        }
    else:
        start = imports + 'import epochcraft.cn.qlogin.ModGate;\nclass '
        end = '\nreturn subscription; }}'
        sources = {name: start + name + ' { AutoCloseable subscribe() {\n' + sample + end
                   for name, sample in [('ModEvents', mod), ('ModExample', subscription)]}
    with tempfile.TemporaryDirectory() as folder:
        files = []
        for name, source in sources.items():
            path = Path(folder) / (name + '.java')
            path.write_text(source, encoding='utf-8')
            files.append(path)
        subprocess.run([JAVAC, '-proc:none', '-encoding', 'UTF-8', '-Xlint:-options', '--release', '8',
                        '-cp', os.pathsep.join(map(str, classpath)), '-d', folder, *files], check=True)
    print('Compiled', len(sources), 'developer examples with', jar.name)


def check():
    count = 0
    for page in pages():
        for url in LINK.findall(page.read_text(encoding='utf-8')):
            if link_target(page, url):
                count += 1
    code = ROOT / 'core/src/main/java/epochcraft/cn/qlogin/Settings.java'
    fields = re.findall(r'^    (?:int|boolean|String) (\w+) = ', code.read_text(), re.MULTILINE)
    manual = (ROOT / REFERENCE).read_text(encoding='utf-8')
    for field in ['config-version', *fields]:
        if field not in manual:
            raise ValueError('Missing configuration key ' + field)
    lang = ROOT / REFERENCE.parent
    english, chinese = [json.loads((lang / (loc + '.json')).read_text(encoding='utf-8'))
                        for loc in ('en_us', 'zh_cn')]
    if set(english) != set(chinese):
        raise ValueError('Missing translations: ' + str(set(english) ^ set(chinese)))
    for key in english:
        if re.findall(r'%[sd]', english[key]) != re.findall(r'%[sd]', chinese[key]):
            raise ValueError('Mismatched translation arguments: ' + key)
    examples_count = 0
    for page in pages():
        for block in snippets(page, 'json'):
            data = json.loads(block)
            unknown = set(data) - set(english) - set(fields) - {'config-version'}
            if unknown:
                raise ValueError('Unknown option in ' + page.name + ': ' + str(unknown))
            examples_count += 1
    print('Verified', examples_count, 'JSON examples,', count, 'local links,', len(fields) + 1, 'configuration keys and', len(english),
          'translation pairs')


if __name__ == '__main__':
    if len(sys.argv) == 1:
        check()
    else:
        path, = sys.argv[1:]
        examples(Path(path).resolve())
