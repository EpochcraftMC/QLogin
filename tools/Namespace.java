import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import net.fabricmc.mappingio.MappingReader;
import net.fabricmc.mappingio.tree.MemoryMappingTree;
import org.objectweb.asm.*;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.Remapper;

/**
 * Build-only name translation for the dedicated server compile classpath.
 * The remapped game jar and its symbol index stay in the local build cache.
 * Intermediary, SRG and Mojang names are resolved from the actual input classes.
 */
public final class Namespace extends Remapper {
    private final MemoryMappingTree moj = new MemoryMappingTree(true);
    private final MemoryMappingTree platform = new MemoryMappingTree(true);
    private final String mode;
    private final Map<String, List<String>> parents = new HashMap<>();

    // Intermediary only names some methods on the declaring interface.
    private void hierarchy(Path input) throws IOException {
        try (var zip = new ZipFile(input.toFile())) {
            var entries = zip.entries();
            while (entries.hasMoreElements()) {
                var entry = entries.nextElement();
                if (!entry.getName().endsWith(".class") || entry.getName().startsWith("META-INF/")) continue;
                var reader = new ClassReader(zip.getInputStream(entry));
                var bases = new ArrayList<>(Arrays.asList(reader.getInterfaces()));
                if (reader.getSuperName() != null) bases.add(reader.getSuperName());
                parents.put(reader.getClassName(), bases);
            }
        }
    }

    Namespace(String mode, Path mojang, Path mapping) throws IOException {
        super(Opcodes.ASM9);
        this.mode = mode;
        if (Files.exists(mojang)) MappingReader.read(mojang, moj);
        if (Files.exists(mapping)) MappingReader.read(mapping, platform);
    }

    private String named(String owner) {
        if (moj.getDstNamespaces().isEmpty()) return owner;
        var c = moj.getClass(owner, 0);
        return c == null ? owner : c.getSrcName();
    }

    @Override public String map(String owner) {
        if (mode.equals("named") || mode.equals("srg-modern")) return named(owner);
        var c = platform.getClass(owner);
        return c == null || c.getDstName(0) == null ? owner : c.getDstName(0);
    }

    private String member(String owner, String name, String desc, boolean method, boolean readable) {
        var named = readable || mode.equals("named");
        var tree = named ? moj : platform;
        if (tree.getDstNamespaces().isEmpty()) return name;
        int src = named ? 0 : -1;
        var c = tree.getClass(owner, src);
        if (c == null) return name;
        var m = method ? c.getMethod(name, desc, src) : c.getField(name, desc, src);
        if (m == null && !method) m = c.getField(name, null, src);
        if (m == null) {
            if (method && !name.startsWith("<") && !named) {
                for (String base : parents.getOrDefault(owner, Collections.emptyList())) {
                    String inherited = member(base, name, desc, true, false);
                    if (!inherited.equals(name)) return inherited;
                }
            }
            return name;
        }
        String result = m.getName(named ? -1 : 0);
        return result == null ? name : result;
    }

    @Override public String mapMethodName(String owner, String name, String desc) {
        return member(owner, name, desc, true, false);
    }
    @Override public String mapFieldName(String owner, String name, String desc) {
        return member(owner, name, desc, false, false);
    }

    // Record each method's real JVM descriptor so that a changed injection point
    // fails the build, even if the mixin itself would compile.
    private ClassVisitor index(ClassVisitor output, PrintWriter report, String owner) {
        String runtime = map(owner);
        report.println("C " + named(owner) + " " + runtime);
        return new ClassVisitor(Opcodes.ASM9, output) {
            @Override public MethodVisitor visitMethod(int access, String name, String desc, String signature, String[] exceptions) {
                report.println("M " + member(owner,name,desc,true,true) + " " +
                        mapMethodName(owner,name,desc) + " " + mapMethodDesc(desc) + " " + access);
                return super.visitMethod(access,name,desc,signature,exceptions);
            }

            @Override public FieldVisitor visitField(int access, String name, String desc, String signature, Object value) {
                report.println("F " + member(owner,name,desc,false,true) + " " +
                        mapFieldName(owner,name,desc) + " " + mapDesc(desc) + " " + access);
                return super.visitField(access,name,desc,signature,value);
            }
        };
    }

    private void translate(Path input, ZipOutputStream out, PrintWriter report) throws IOException {
        try (var zip = new ZipFile(input.toFile())) {
            var entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                String file = entry.getName();
                if (!file.endsWith(".class") || file.startsWith("META-INF/") || file.equals("module-info.class")) continue;
                var reader = new ClassReader(zip.getInputStream(entry));
                String owner = reader.getClassName();
                var writer = new ClassWriter(0);
                ClassVisitor visitor = new ClassRemapper(writer, this);
                if (!owner.contains("/") || owner.startsWith("net/minecraft/")) visitor = index(visitor, report, owner);
                reader.accept(visitor, 0);
                out.putNextEntry(new ZipEntry(map(owner) + ".class"));
                out.write(writer.toByteArray());
                out.closeEntry();
            }
        }
    }

    public static void main(String[] args) throws Exception {
        var ns = new Namespace(args[0], Path.of(args[1]), Path.of(args[2]));
        try (var out = new ZipOutputStream(new BufferedOutputStream(Files.newOutputStream(Path.of(args[3]))));
             var report = new PrintWriter(Files.newBufferedWriter(Path.of(args[4])))) {
            out.setLevel(1);
            if (!ns.mode.equals("named")) ns.hierarchy(Path.of(args[5]));
            for (int i = 5; i < args.length; i++) ns.translate(Path.of(args[i]), out, report);
        }
    }
}
