package dev.qlogincheck;

import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint;

/** Test-only pre-launch hook. No server, world or EULA change is needed. */
public final class LoaderProbe implements PreLaunchEntrypoint {
    @Override public void onPreLaunch() {
        try {
            ClassLoader cl = getClass().getClassLoader();
            Class<?> gate = Class.forName("epochcraft.cn.qlogin.ModGate$Player",false,cl);
            Class<?> handler = Class.forName(System.getProperty("check.handler"),false,cl);
            if (!gate.isAssignableFrom(handler)) throw new AssertionError("Connection mixin missing");
            Class<?> entity = Class.forName(System.getProperty("check.entity"),false,cl);
            boolean riding = false;
            for (java.lang.reflect.Method method : entity.getDeclaredMethods()) {
                if (method.getName().contains("qlogin$mount")) riding = true;
            }
            if (!riding) throw new AssertionError("Riding mixin missing");
            String tree = System.getProperty("check.commands");
            if (tree != null) {
                Class<?> commands = Class.forName(tree,false,cl);
                boolean applied = false;
                for (java.lang.reflect.Method method : commands.getDeclaredMethods()) {
                    if (method.getName().contains("qlogin")) applied = true;
                }
                if (!applied) throw new AssertionError("CommandTree mixin missing");
            }
            Class.forName("org.sqlite.JDBC",true,cl);
            Class.forName("at.favre.lib.crypto.bcrypt.BCrypt",true,cl);
            Class.forName("at.favre.lib.bytes.Bytes",true,cl);
            System.out.println("PASS QLogin real loader mixin check");
        } catch (Throwable failure) {
            failure.printStackTrace();
            System.exit(3);
        }
        System.exit(0);
    }
}
