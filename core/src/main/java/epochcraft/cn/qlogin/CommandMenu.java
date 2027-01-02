package epochcraft.cn.qlogin;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Completion never enumerates players, files, or values. The same menu drives help and suggestions. */
final class CommandMenu {
    private static final List<String> STAFF = Arrays.asList("status","doctor","reload","info","lock","unregister");
    private static final List<String> CONSOLE = Arrays.asList("reset","clear2fa","migrate");

    private CommandMenu() {}

    static List<String> match(List<String> literals, String partial) {
        String prefix = partial.toLowerCase(Locale.ROOT);
        List<String> result = new ArrayList<>();
        for (String verb : literals) if (verb.startsWith(prefix)) result.add(verb);
        return result;
    }

    static List<String> admin(String[] args, boolean console) {
        if (console && args.length == 2 && args[0].equalsIgnoreCase("migrate"))
            return match(Arrays.asList("preview","apply"), args[1]);
        if (args.length != 1) return Collections.emptyList();
        List<String> labels = new ArrayList<>(STAFF);
        if (console) labels.addAll(CONSOLE);
        return match(labels, args[0]);
    }

    static String help(Settings cfg, boolean console) {
        return cfg.text("admin.help") + (console ? " · " + cfg.text("admin.console_menu") : "");
    }

    static List<String> actions(boolean account, boolean totp, boolean email, boolean setup, boolean verify,
                                Settings cfg) {
        List<String> result = new ArrayList<>();
        if (account) {
            result.add("status");
            result.add("password");
            if (totp) result.add("totp disable");
            else if (cfg.totp_enrollment) {
                result.add("totp setup");
                if (setup) result.add("totp confirm");
            }
            if (cfg.email_enabled) {
                result.add("email bind");
                if (verify) result.add("email verify");
            }
            if (email) result.add("email unbind");
        }
        result.add("logout");
        return result;
    }

    static List<String> complete(List<String> actions, String[] args) {
        if (args.length < 1 || args.length > 2) return Collections.emptyList();
        List<String> choices = new ArrayList<>();
        for (String action : actions) {
            String[] path = action.split(" ");
            if (path.length < args.length || (args.length == 2 && !path[0].equalsIgnoreCase(args[0]))) continue;
            String value = path[args.length - 1];
            if (!choices.contains(value)) choices.add(value);
        }
        return match(choices, args[args.length - 1]);
    }

    static String describe(Settings settings, List<String> actions) {
        List<String> labels = new ArrayList<>();
        for (String action : actions) {
            String key = "menu." + action.replace(' ', '.');
            String hint = settings.text(key);
            labels.add(action + (hint.isEmpty() ? "" : " " + hint));
        }
        return "/account " + String.join(" · ", labels);
    }
}
