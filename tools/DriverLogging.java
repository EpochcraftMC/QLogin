import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipFile;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.Remapper;

/**
 * Quilt 1.17.x splits the Log4j types of the server and Knot. Isolate the driver's
 * optional SLF4J dependency, including its reflective lookup, so sqlite-jdbc
 * selects its own JDK logger. No change to global logging or SQLite operations.
 */
public final class DriverLogging extends Remapper {
    private static final String PREFIX = "epochcraft/cn/qlogin/internal/";

    @Override public String map(String type) {
        return type.startsWith("org/slf4j/") ? PREFIX + type : type;
    }

    @Override public Object mapValue(Object value) {
        if ("org.slf4j.Logger".equals(value)) return map("org/slf4j/Logger").replace('/', '.');
        return super.mapValue(value);
    }

    public static void main(String[] args) throws Exception {
        try (ZipFile jar = new ZipFile(args[0])) {
            for (String suffix : new String[]{"", "$SLF4JLogger"}) {
                String name = "org/sqlite/util/LoggerFactory" + suffix + ".class";
                ClassReader reader = new ClassReader(jar.getInputStream(jar.getEntry(name)));
                ClassWriter writer = new ClassWriter(0);
                reader.accept(new ClassRemapper(writer, new DriverLogging()), 0);
                Path out = Path.of(args[1], name);
                Files.createDirectories(out.getParent());
                Files.write(out, writer.toByteArray());
            }
        }
    }
}
