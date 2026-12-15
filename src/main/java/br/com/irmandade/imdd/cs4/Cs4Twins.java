package br.com.irmandade.imdd.cs4;

import br.com.irmandade.imdd.dynamic.DynamicState;
import br.com.irmandade.imdd.tab.TabText;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;

import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Capacete Lendário dos Gêmeos (CS4): dois jogadores com o capacete equipado dividem a mesma vida;
 * se um morre, o outro morre com a mesma causa.
 *
 * Regras:
 *  - O par se forma por ordem de quem equipou: 1º com 2º, 3º com 4º... Com número ímpar, o último espera um parceiro.
 *  - Pares já formados não mudam quando entra mais gente; se um tira o capacete / sai / está em creativo ou espectador,
 *    o elo se desfaz e o outro volta a esperar.
 *  - Ao formar o par, os dois ficam com a média das vidas.
 *  - Depois disso qualquer mudança de vida (dano ou cura) de um é copiada para o outro (sincronizado a cada tick).
 *  - A Respiração Aquática 2 do capacete está em Cs4Effects.
 */
public final class Cs4Twins {
    private static final Set<UUID> ORDER = new LinkedHashSet<>();     // quem usa o capacete, na ordem em que equipou
    private static final Map<UUID, UUID> PAIR = new HashMap<>();      // nos dois sentidos: A->B e B->A
    private static final Map<UUID, Float> LAST = new HashMap<>();     // última vida compartilhada (chave: os dois do par)

    private Cs4Twins() {}

    public static void init() {
        ServerTickEvents.END_SERVER_TICK.register(Cs4Twins::tick);

        // "Morre o outro com a mesma morte": o parceiro morre com a mesma causa (die() ignora totem)
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (!DynamicState.isCs4() || !(entity instanceof ServerPlayer p)) return;
            UUID partnerId = PAIR.remove(p.getUUID());
            if (partnerId == null) return;
            PAIR.remove(partnerId);
            LAST.remove(p.getUUID());
            LAST.remove(partnerId);
            ServerPlayer partner = ((ServerLevel) p.level()).getServer().getPlayerList().getPlayer(partnerId);
            if (partner == null || !partner.isAlive()) return;
            partner.getCombatTracker().recordDamage(source, partner.getHealth());   // sem isto a mensagem sairia só "morreu"
            partner.setHealth(0.0f);
            partner.die(source);
        });
    }

    private static boolean eligible(ServerPlayer p) {
        return p.isAlive() && !p.isSpectator() && !p.isCreative()
                && Cs4Relics.is(p.getItemBySlot(EquipmentSlot.HEAD), Cs4Relics.CAPACETE);
    }

    private static void tick(MinecraftServer server) {
        if (!DynamicState.isCs4()) {
            if (!ORDER.isEmpty() || !PAIR.isEmpty()) { ORDER.clear(); PAIR.clear(); LAST.clear(); }
            return;
        }
        Map<UUID, ServerPlayer> wearers = new LinkedHashMap<>();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) if (eligible(p)) wearers.put(p.getUUID(), p);

        ORDER.retainAll(wearers.keySet());   // saiu: perde a vez
        ORDER.addAll(wearers.keySet());      // novos entram no fim da fila

        // desfaz os elos quebrados
        for (Iterator<Map.Entry<UUID, UUID>> it = PAIR.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<UUID, UUID> e = it.next();
            if (wearers.containsKey(e.getKey()) && wearers.containsKey(e.getValue())) continue;
            ServerPlayer stayed = wearers.get(e.getKey());
            it.remove();
            LAST.remove(e.getKey());
            if (stayed != null) stayed.sendSystemMessage(TabText.parse("&dECS &7» &fO elo dos gêmeos foi desfeito. Você espera um novo parceiro."));
        }

        // forma pares novos entre quem está sem parceiro (ordem de chegada)
        UUID waiting = null;
        for (UUID id : ORDER) {
            if (PAIR.containsKey(id)) continue;
            if (waiting == null) { waiting = id; continue; }
            form(wearers.get(waiting), wearers.get(id));
            waiting = null;
        }

        // sincroniza a vida de cada par (uma vez por par)
        for (Map.Entry<UUID, UUID> e : PAIR.entrySet()) {
            if (e.getKey().compareTo(e.getValue()) > 0) continue;
            sync(wearers.get(e.getKey()), wearers.get(e.getValue()));
        }
    }

    private static void form(ServerPlayer a, ServerPlayer b) {
        PAIR.put(a.getUUID(), b.getUUID());
        PAIR.put(b.getUUID(), a.getUUID());
        float shared = Math.min((a.getHealth() + b.getHealth()) / 2.0f, Math.min(a.getMaxHealth(), b.getMaxHealth()));
        a.setHealth(shared);
        b.setHealth(shared);
        LAST.put(a.getUUID(), shared);
        LAST.put(b.getUUID(), shared);
        a.sendSystemMessage(TabText.parse("&dECS &7» &fVocê e &e" + b.getName().getString() + " &fagora dividem a mesma vida!"));
        b.sendSystemMessage(TabText.parse("&dECS &7» &fVocê e &e" + a.getName().getString() + " &fagora dividem a mesma vida!"));
    }

    private static void sync(ServerPlayer a, ServerPlayer b) {
        float last = LAST.getOrDefault(a.getUUID(), a.getHealth());
        float ha = a.getHealth(), hb = b.getHealth();
        if (ha == last && hb == last) return;
        float next = (ha != last && hb != last) ? Math.min(ha, hb) : (ha != last ? ha : hb);   // os dois mudaram: vale o menor
        next = Math.min(next, Math.min(a.getMaxHealth(), b.getMaxHealth()));
        if (next <= 0.0f) return;   // morte: tratada no AFTER_DEATH
        apply(a, next, ha != last);
        apply(b, next, hb != last);
        LAST.put(a.getUUID(), next);
        LAST.put(b.getUUID(), next);
    }

    /** Copia a vida; quem só recebeu o dano do parceiro também mostra a animação de dano. */
    private static void apply(ServerPlayer p, float next, boolean tookItself) {
        float cur = p.getHealth();
        if (cur == next) return;
        p.setHealth(next);
        if (next < cur && !tookItself) ((ServerLevel) p.level()).broadcastEntityEvent(p, (byte) 2);
    }
}
