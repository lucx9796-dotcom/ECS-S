package br.com.irmandade.imdd.dynamic;

import br.com.irmandade.imdd.tab.TabText;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * /dinamica            abre a tela de escolha (ou mostra a dinâmica atual se não houver cliente com o mod)
 * /dinamica status     mostra a dinâmica atual
 * /dinamica imdd       relíquias + Dia do Expurgo
 * /dinamica cs         relíquias, sem eventos (sem Dia do Expurgo)
 * /dinamica imdd1 | imdd2 | imdd4 | cs1 | cs3 | cs5   demais temporadas
 */
public final class DynamicCommand {
    private DynamicCommand() {}

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        LiteralArgumentBuilder<CommandSourceStack> root = Commands.literal("dinamica")
                .requires(DynamicState.op())
                .executes(ctx -> menu(ctx))
                .then(Commands.literal("status").executes(ctx -> status(ctx)));
        for (String id : DynamicState.ALL) {
            root.then(Commands.literal(id.equals(DynamicState.CS4) ? "cs" : id)   // o id salvo no mundo continua "cs4" (temporada 4)
                    .executes(ctx -> change(ctx, id)));
        }
        dispatcher.register(root);
    }

    private static int status(CommandContext<CommandSourceStack> ctx) {
        String cur = DynamicState.current();
        String msg = "&dECS &7» &fDinâmica atual: &e" + DynamicState.label(cur) + (cur == null ? " &7(escolha com /dinamica imdd ou /dinamica cs)" : "");
        ctx.getSource().sendSuccess(() -> TabText.parse(msg), false);
        return 1;
    }

    private static int menu(CommandContext<CommandSourceStack> ctx) {
        status(ctx);
        if (ctx.getSource().getEntity() instanceof ServerPlayer p) DynamicState.sendOpen(p, false);
        return 1;
    }

    private static int change(CommandContext<CommandSourceStack> ctx, String id) {
        CommandSourceStack src = ctx.getSource();
        String cur = DynamicState.current();
        if (id.equals(cur)) {
            src.sendFailure(Component.literal("A dinâmica " + DynamicState.label(id) + " já está ativa."));
            return 0;
        }
        String by = src.getTextName();
        DynamicState.switchTo(src.getServer(), id, by);
        return 1;
    }
}
