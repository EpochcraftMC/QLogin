import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.tree.ArgumentCommandNode;
import net.minecraft.SharedConstants;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.SuggestionBox;
import net.minecraft.commands.arguments.SerializableArgument;
import net.minecraft.server.Bootstrap;

/** Convert the packaged command nodes just as the 26.4+ server does before it opens a world. */
public final class CommandTreeProbe {
    public static void main(String[] args) throws Exception {
        CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();
        var register = Class.forName("epochcraft.cn.qlogin.mixin.CommandTree")
                .getDeclaredMethod("qlogin$register", CommandDispatcher.class);
        register.setAccessible(true);
        register.invoke(null, dispatcher);
        for (String label : new String[]{"login", "l", "log", "register", "reg", "recover", "logout",
                "changepassword", "cpw", "changepw", "account", "qlogin", "loginmod"}) {
            var root = dispatcher.getRoot().getChild(label);
            if (root == null || !(root.getChild("args") instanceof ArgumentCommandNode<?, ?> argument)) {
                throw new AssertionError("Missing arguments for " + label);
            }
            SerializableArgument.castOrThrow(argument.getType());
            var suggestions = argument.getCustomSuggestions();
            if (label.equals("account") || label.equals("qlogin") || label.equals("loginmod")) {
                if (suggestions == null) throw new AssertionError("Missing command completion");
                var wrapped = net.minecraft.commands.suggestions.CustomSuggestion.unwrapOrThrow(suggestions);
                if (wrapped.serializable() != net.minecraft.commands.suggestions.AskServer.INSTANCE)
                    throw new AssertionError("Only the server may suggest account actions");
            } else if (suggestions != null) throw new AssertionError("No completion on login credentials");
        }
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        SuggestionBox.fromFullTree(dispatcher);
        System.out.println("PASS QLogin server command suggestions and serializable arguments");
    }
}
