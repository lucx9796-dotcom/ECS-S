package br.com.irmandade.imdd.dynamic;

import br.com.irmandade.imdd.Imdd;
import br.com.irmandade.imdd.expurgo.Expurgo;
import br.com.irmandade.imdd.net.DynamicChoosePayload;
import br.com.irmandade.imdd.net.DynamicOpenPayload;
import br.com.irmandade.imdd.tab.TabText;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * Dinâmica do servidor (por mundo). Só uma fica ativa:
 *  - IMDD: relíquias, sorteio/entrega e Dia do Expurgo (tudo do mod Irmandade);
 *  - CS4: relíquias lendárias próprias (pacote cs4/), sem eventos e sem as relíquias do IMDD.
 * O /hardcore e os utilitários (/pvp, /tab, /desaparecer, /spawn) não dependem da dinâmica.
 *
 * Mundo novo: ninguém sem OP entra (kick) até um ADM escolher a dinâmica na tela "Dinamicas" (ou por /dinamica).
 * Mundo que já tinha jogadores antes desta função: assume IMDD (era o que já rodava).
 * Salvo em &lt;mundo&gt;/imdd_dynamic.json.
 */
public final class DynamicState {
    public static final String IMDD = "imdd";
    public static final String CS4 = "cs4";
    public static final String IMDD1 = "imdd1", IMDD2 = "imdd2", IMDD4 = "imdd4", CS1 = "cs1", CS3 = "cs3", CS5 = "cs5";
    public static final List<String> ALL = List.of(IMDD, CS4, IMDD1, IMDD2, IMDD4, CS1, CS3, CS5);

    private static final Gson GSON = new Gson();
    private static final Predicate<CommandSourceStack> OP = Commands.hasPermission(Commands.LEVEL_GAMEMASTERS);
    private static volatile String current = null;   // null = ainda não escolhida
    private static MinecraftServer server;

    private DynamicState() {}

    // ---------- consulta ----------

    /** id da dinâmica ativa, ou null se o servidor ainda não escolheu. */
    public static String current() { return current; }

    public static boolean isSet() { return current != null; }

    public static boolean is(String id) { return id.equals(current); }

    /** true só na dinâmica IMDD: Dia do Expurgo e demais eventos. */
    public static boolean isImdd() { return IMDD.equals(current); }

    /** true só na dinâmica CS4: relíquias lendárias do pacote CS4 (pacote cs4/). */
    public static boolean isCs4() { return CS4.equals(current); }

    /** true só no IMDD: relíquias do IMDD (entrega, sorteio, habilidades). Na CS4 elas ficam inativas. */
    public static boolean hasImddRelics() { return IMDD.equals(current); }

    public static String label(String id) {
        if (id == null) return "nenhuma";
        return switch (id) {
            case IMDD -> "IMDD 5";
            case IMDD1 -> "IMDD 1";
            case IMDD2 -> "IMDD 2 (Life Steal)";
            case IMDD4 -> "IMDD 4";
            case CS1 -> "CS 1";
            case CS3 -> "CS 3";
            case CS4 -> "CS 4";
            case CS5 -> "CS 5";
            default -> "nenhuma";
        };
    }

    /** /expurgo: só para OP e só na dinâmica IMDD. */
    public static Predicate<CommandSourceStack> imddOp() { return OP.and(src -> isImdd()); }

    /** /relics: só para OP e nas dinâmicas com relíquias (IMDD 5 ou CS4). */
    public static Predicate<CommandSourceStack> relicsOp() { return OP.and(src -> isImdd() || isCs4()); }

    public static Predicate<CommandSourceStack> op() { return OP; }

    public static boolean isAdmin(ServerPlayer p) {
        try { if (OP.test(p.createCommandSourceStack())) return true; } catch (Exception ignored) {}
        // mundo local (host): o dono sempre consegue escolher
        return server != null && !server.isDedicatedServer() && server.getPlayerList().getPlayerCount() <= 1;
    }

    // ---------- init ----------

    public static void init() {
        ServerLifecycleEvents.SERVER_STARTED.register(DynamicState::load);
        ServerLifecycleEvents.SERVER_STOPPED.register(s -> { server = null; current = null; });
        ServerPlayConnectionEvents.JOIN.register((handler, sender, s) -> onJoin(handler.getPlayer()));
        ServerTickEvents.END_SERVER_TICK.register(s -> {
            // enquanto não escolhida, reabre a tela dos ADMs a cada 2s (a tela de carregamento do mundo pode fechá-la)
            if (current != null || s.getTickCount() % 40 != 0) return;
            for (ServerPlayer p : s.getPlayerList().getPlayers()) if (isAdmin(p)) sendOpen(p, false);
        });
        ServerPlayNetworking.registerGlobalReceiver(DynamicChoosePayload.TYPE, (payload, context) -> {
            ServerPlayer p = context.player();
            if (server == null || !isAdmin(p) || !ALL.contains(payload.id())) return;
            if (payload.id().equals(current)) return;
            switchTo(server, payload.id(), p.getName().getString());
        });
    }

    private static void onJoin(ServerPlayer p) {
        if (current != null) return;
        if (!isAdmin(p)) {
            p.connection.disconnect(Component.literal("O servidor ainda não foi configurado.\nUm ADM precisa entrar e escolher a dinâmica. Tente de novo em instantes."));
            return;
        }
        sendOpen(p, true);
    }

    /** Abre a tela "Dinamicas" para um ADM. Sem o mod no cliente, avisa no chat. */
    public static void sendOpen(ServerPlayer p, boolean chatFallback) {
        if (ServerPlayNetworking.canSend(p, DynamicOpenPayload.TYPE)) {
            ServerPlayNetworking.send(p, new DynamicOpenPayload(current == null ? "" : current, true));
        } else if (chatFallback) {
            p.sendSystemMessage(TabText.parse("&dECS &7» &fEscolha a dinâmica: &e/dinamica imdd &fou &e/dinamica cs"));
        }
    }

    // ---------- troca ----------

    /**
     * Troca a dinâmica. Saindo do IMDD: encerra o Dia do Expurgo, apaga TODAS as relíquias (online e offline)
     * e zera entrega/contadores. Voltando ao IMDD (vindo de outra): novo sorteio de relíquias para todos.
     * Retorna false se a dinâmica for inválida ou já for a atual.
     */
    public static boolean switchTo(MinecraftServer s, String id, String by) {
        if (!ALL.contains(id) || id.equals(current)) return false;
        String old = current;
        current = id;   // já vale: os ganchos do IMDD passam a ficar inativos antes da limpeza
        save();
        Imdd.LOGGER.info("Dinâmica: {} -> {} (por {})", old, id, by);

        if (IMDD.equals(old)) leaveImdd(s);   // as relíquias continuam: só os eventos acabam
        br.com.irmandade.imdd.season.Seasons.onSwitch(s, id);

        for (ServerPlayer p : s.getPlayerList().getPlayers()) {
            s.getCommands().sendCommands(p);   // /relics e /expurgo aparecem/somem
            if (ServerPlayNetworking.canSend(p, DynamicOpenPayload.TYPE)) ServerPlayNetworking.send(p, new DynamicOpenPayload(id, false)); // fecha a tela
        }
        s.getPlayerList().broadcastSystemMessage(TabText.parse("&dECS &7» &fDinâmica do servidor: &e" + label(id) + "&f."), false);
        return true;
    }

    /** Saindo do IMDD: o Dia do Expurgo (evento) é encerrado. Relíquias e entregas seguem valendo na CS4. */
    private static void leaveImdd(MinecraftServer s) {
        if (Expurgo.isActive()) Expurgo.end(s);
    }

    // ---------- persistência (na pasta do mundo) ----------

    private static Path file(MinecraftServer s) { return s.getWorldPath(LevelResource.ROOT).resolve("imdd_dynamic.json"); }

    private static void load(MinecraftServer s) {
        server = s;
        current = null;
        try {
            Path f = file(s);
            if (Files.exists(f)) {
                JsonObject o = GSON.fromJson(Files.readString(f), JsonObject.class);
                if (o != null && o.has("dynamic") && !o.get("dynamic").isJsonNull()) {
                    String id = o.get("dynamic").getAsString();
                    if (ALL.contains(id)) current = id;
                }
                return;
            }
            // primeira vez neste mundo: se já havia jogadores, o mundo rodava o IMDD; se é novo, o ADM escolhe
            if (worldHasPlayers(s)) current = IMDD;
            save();
        } catch (Exception e) {
            Imdd.LOGGER.error("Falha ao ler imdd_dynamic.json", e);
        }
    }

    private static boolean worldHasPlayers(MinecraftServer s) {
        Path dir = s.getWorldPath(LevelResource.PLAYER_DATA_DIR);
        if (!Files.isDirectory(dir)) return false;
        try (Stream<Path> files = Files.list(dir)) {
            return files.anyMatch(p -> p.getFileName().toString().endsWith(".dat"));
        } catch (Exception e) {
            return false;
        }
    }

    private static void save() {
        if (server == null) return;
        try {
            JsonObject o = new JsonObject();
            o.addProperty("dynamic", current);
            Files.writeString(file(server), GSON.toJson(o));
        } catch (Exception e) {
            Imdd.LOGGER.error("Falha ao salvar imdd_dynamic.json", e);
        }
    }
}
