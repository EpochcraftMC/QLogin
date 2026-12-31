package top.chenray.qlogin.paper.listener;

import top.chenray.qlogin.paper.PasswordHasher;

public final class PaperTest {
    public static void main(String[] args) {
        for (String label : new String[]{"login","l","log","register","reg"}) {
            if (PlayerListener.preLoginCommand(label) == null) throw new AssertionError(label);
        }
        for (String label : new String[]{"loginmod","logout","changepassword","help","", "loginextra","/"}) {
            if (PlayerListener.preLoginCommand(label) != null) throw new AssertionError(label);
        }
        String stored = PasswordHasher.createPasswordHash("sample");
        if (!PasswordHasher.verifyPassword("sample", stored)) throw new AssertionError();
        if (PasswordHasher.verifyPassword("incorrect", stored)) throw new AssertionError();
        System.out.println("PASS Paper command policy and stored password compatibility");
    }
}
