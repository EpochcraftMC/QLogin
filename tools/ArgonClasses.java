import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Queue;
import java.util.Set;
import java.util.zip.ZipFile;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.Remapper;

/** Isolate the lightweight Argon2 API without shipping or installing a JCA provider. */
public final class ArgonClasses extends Remapper {
    private final Queue<String> pending = new ArrayDeque<>();
    private final Set<String> seen = new HashSet<>();
    private static final String BASE = "org/bouncycastle/";

    @Override public String map(String type) {
        if (!type.startsWith(BASE)) return type;
        if (seen.add(type)) pending.add(type);
        return "epochcraft/cn/qlogin/internal/bc/" + type.substring(BASE.length());
    }

    private void relocate(Path root, ClassReader reader) throws IOException {
        ClassWriter result = new ClassWriter(0);
        reader.accept(new ClassRemapper(result, this), 0);
        Path out = root.resolve(map(reader.getClassName()) + ".class");
        Files.createDirectories(out.getParent());
        Files.write(out, result.toByteArray());
    }

    public static void main(String[] args) throws IOException {
        Path root = Path.of(args[1]);
        ArgonClasses bundle = new ArgonClasses();
        Path entrypoint = root.resolve("epochcraft/cn/qlogin/ArgonPassword.class");
        bundle.relocate(root, new ClassReader(Files.readAllBytes(entrypoint)));
        try (ZipFile lib = new ZipFile(args[0])) {
            while (!bundle.pending.isEmpty()) {
                String name = bundle.pending.remove() + ".class";
                var entry = lib.getEntry(name);
                if (entry == null) throw new IOException("Missing dependency " + name);
                try (var stream = lib.getInputStream(entry)) {
                    bundle.relocate(root, new ClassReader(stream));
                }
            }
        }
        System.out.println("Isolated Bouncy Castle classes: " + bundle.seen.size());
    }
}
