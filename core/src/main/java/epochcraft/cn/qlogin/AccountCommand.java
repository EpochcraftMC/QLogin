package epochcraft.cn.qlogin;

import java.util.Locale;

/** Match exact verbs and arities. Never normalize credential values or redispatch a server command. */
final class AccountCommand {
    enum Action { HELP, STATUS, PASSWORD, TOTP_SETUP, TOTP_CONFIRM, TOTP_DISABLE, EMAIL_BIND, EMAIL_VERIFY, EMAIL_UNBIND }

    final Action action;
    final boolean legacy;
    final String first, second;

    private AccountCommand(Action action, boolean legacy, String[] words, int start) {
        this.action = action;
        this.legacy = legacy;
        first = start < words.length ? words[start] : "";
        second = start + 1 < words.length ? words[start + 1] : "";
    }

    static boolean logout(String root, String[] words) {
        return root.equals("logout") || (root.equals("account") && words.length == 2 &&
                words[1].equalsIgnoreCase("logout"));
    }

    static AccountCommand parse(String root, String[] words) {
        int n = words.length;
        AccountCommand help = new AccountCommand(Action.HELP, false, words, n);
        if (!root.equals("account")) {
            if (n == 3 && (root.equals("cpw") || root.equals("changepw") || root.equals("changepassword")))
                return new AccountCommand(Action.PASSWORD, true, words, 1);
            return help;
        }
        if (n < 2) return help;
        String verb = words[1].toLowerCase(Locale.ROOT);
        String sub = n > 2 ? words[2].toLowerCase(Locale.ROOT) : "";
        switch (verb) {
            case "status":
                if (n == 2) return new AccountCommand(Action.STATUS, false, words, n);
                break;
            case "password":
                if (n == 4) return new AccountCommand(Action.PASSWORD, false, words, 2);
                break;
            case "totp":
                switch (sub) {
                    case "setup": return n == 4 ? new AccountCommand(Action.TOTP_SETUP, false, words, 3) : help;
                    case "confirm": return n == 4 ? new AccountCommand(Action.TOTP_CONFIRM, false, words, 3) : help;
                    case "disable": return n == 5 ? new AccountCommand(Action.TOTP_DISABLE, false, words, 3) : help;
                    default:
                        if (n == 3 && !sub.isEmpty()) return new AccountCommand(Action.TOTP_SETUP, true, words, 2);
                }
                break;
            case "email":
                switch (sub) {
                    case "bind": return n == 5 ? new AccountCommand(Action.EMAIL_BIND, false, words, 3) : help;
                    case "verify": return n == 4 ? new AccountCommand(Action.EMAIL_VERIFY, false, words, 3) : help;
                    case "unbind": return n == 4 ? new AccountCommand(Action.EMAIL_UNBIND, false, words, 3) : help;
                    default:
                        if (n == 4) return new AccountCommand(Action.EMAIL_BIND, true, words, 2);
                }
                break;
            case "confirm": if (n == 3) return new AccountCommand(Action.TOTP_CONFIRM, true, words, 2); break;
            case "disable": if (n == 4) return new AccountCommand(Action.TOTP_DISABLE, true, words, 2); break;
            case "verify": if (n == 3) return new AccountCommand(Action.EMAIL_VERIFY, true, words, 2); break;
            case "unbind": if (n == 3) return new AccountCommand(Action.EMAIL_UNBIND, true, words, 2); break;
            default: break;
        }
        return help;
    }
}
