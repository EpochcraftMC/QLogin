import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.jar.*;
import org.objectweb.asm.*;

/** Resolve Bukkit member references against each published server API without starting a world. */
public final class CheckApi {
    private record Ref(String owner, String name, String desc) {}
    private static final Set<Ref> refs = new LinkedHashSet<>();
    private static final Set<String> types = new TreeSet<>();

    private static boolean resolves(JarFile api, String owner, Ref ref, Set<String> seen) throws IOException {
        if (owner == null || !seen.add(owner)) return false;
        var entry = api.getJarEntry(owner + ".class");
        if (entry == null) return false;
        var reader = new ClassReader(api.getInputStream(entry));
        boolean[] found = {false};
        reader.accept(new ClassVisitor(Opcodes.ASM9) {
            @Override public MethodVisitor visitMethod(int a,String name,String desc,String s,String[] e) {
                if (ref.name.equals(name) && ref.desc.equals(desc)) found[0] = true;
                return null;
            }
            @Override public FieldVisitor visitField(int a,String name,String desc,String s,Object value) {
                if (ref.name.equals(name) && ref.desc.equals(desc)) found[0] = true;
                return null;
            }
        }, ClassReader.SKIP_CODE);
        if (found[0]) return true;
        for (String iface : reader.getInterfaces()) if (resolves(api,iface,ref,seen)) return true;
        return resolves(api, reader.getSuperName(), ref, seen);
    }

    public static void main(String[] args) throws Exception {
        try (var plugin = new JarFile(args[0])) {
            for (var entry : Collections.list(plugin.entries())) {
                if (!entry.getName().startsWith("epochcraft/cn/qlogin/paper/") ||
                        entry.getName().contains("/metrics/") || entry.getName().contains("/internal/") || !entry.getName().endsWith(".class")) continue;
                var reader = new ClassReader(plugin.getInputStream(entry));
                if (reader.readUnsignedShort(6) != 52) throw new AssertionError("Java 8 required");
                reader.accept(new ClassVisitor(Opcodes.ASM9) {
                    @Override public MethodVisitor visitMethod(int a,String n,String desc,String s,String[] ex) {
                        for (Type t : Type.getArgumentTypes(desc)) {
                            if (t.getSort() == Type.OBJECT && t.getInternalName().startsWith("org/bukkit/")) {
                                types.add(t.getInternalName());
                            }
                        }
                        return new MethodVisitor(Opcodes.ASM9) {
                            @Override public void visitLdcInsn(Object value) {
                                if (value instanceof Type t && t.getSort() == Type.OBJECT &&
                                        t.getInternalName().startsWith("org/bukkit/")) types.add(t.getInternalName());
                            }
                            @Override public void visitMethodInsn(int op,String owner,String name,String d,boolean itf) {
                                if (owner.startsWith("org/bukkit/")) refs.add(new Ref(owner,name,d));
                            }
                            @Override public void visitFieldInsn(int op,String owner,String name,String d) {
                                if (owner.startsWith("org/bukkit/")) refs.add(new Ref(owner,name,d));
                            }
                        };
                    }
                },0);
            }
        }
        if (refs.isEmpty() || types.isEmpty() || args.length < 2) throw new AssertionError("Empty API test");
        for (int i = 1; i < args.length; i++) {
            try (var api = new JarFile(args[i])) {
                if (api.getEntry("org/bukkit/event/entity/EntityMountEvent.class") == null &&
                        api.getEntry("org/spigotmc/event/entity/EntityMountEvent.class") == null)
                    throw new NoClassDefFoundError(args[i] + " missing EntityMountEvent");
                for (String type : types) if (api.getJarEntry(type + ".class") == null)
                    throw new NoClassDefFoundError(args[i]+" "+type);
                for (Ref ref : refs) if (!resolves(api,ref.owner,ref,new HashSet<>()))
                    throw new NoSuchMethodError(args[i]+" "+ref);
                System.out.println("PASS " + Path.of(args[i]).getFileName() + " (" + refs.size() + " members)");
            }
        }
    }
}
