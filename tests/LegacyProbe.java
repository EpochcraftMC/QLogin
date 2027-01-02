import java.util.*;
import java.lang.reflect.*;
import java.sql.*;
import epochcraft.cn.qlogin.Gate;
import epochcraft.cn.qlogin.ModGate;
public final class LegacyProbe {
    public static void main(String... args) throws Exception {
        ClassLoader cl=LegacyProbe.class.getClassLoader();
        Class<?> adapter=Class.forName("epochcraft.cn.qlogin.LoginMod",false,cl);
        Class<?> bridge=Class.forName("epochcraft.cn.qlogin.LoginMod$Bridge",false,cl);
        if(!ModGate.Player.class.isAssignableFrom(bridge))throw new AssertionError();
        if(adapter.getDeclaredAnnotations().length==0)throw new AssertionError("No mod annotation");
        if(bridge.getDeclaredMethods().length<8)throw new AssertionError("No player adapter");
        Set<String> events=new TreeSet<>(Arrays.asList("tick","mount","logout","chat","interact","attack","command","breakBlock","pickup","damage","open"));
        for(Method m:adapter.getDeclaredMethods()) {
            if(m.getDeclaredAnnotations().length>0 && m.getParameterCount()==1)events.remove(m.getName());
        }
        if(!events.isEmpty())throw new AssertionError("Missing hooks "+events);
        if(args.length > 0 && args[0].equals("1.12.2")) {
            Class<?> command=Class.forName("epochcraft.cn.qlogin.LoginMod$AuthCommand",false,cl);
            Method permission=command.getDeclaredMethod("func_184882_a",
                    Class.forName("net.minecraft.server.MinecraftServer",false,cl),
                    Class.forName("net.minecraft.command.ICommandSender",false,cl));
            if(permission.getReturnType()!=boolean.class)throw new AssertionError("Legacy command gate missing");
        }
        if(!Gate.allowed("login") || Gate.allowed("loginmod") || !ModGate.locked(new Object()))throw new AssertionError();
        Class.forName("org.sqlite.JDBC");
        try(Connection c=DriverManager.getConnection("jdbc:sqlite::memory:"); Statement st=c.createStatement()){
            st.execute("CREATE TABLE check_install (id INTEGER)");
        }
        System.out.println("PASS Java 8 class verification, Forge event signatures and SQLite");
    }
}
