package br.com.irmandade.imdd.mixin;

import br.com.irmandade.imdd.cs4.Cs4Abilities;
import br.com.irmandade.imdd.cs4.Cs4Relics;
import net.minecraft.world.item.ItemCooldowns;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Escudo Lendário: mostra o cooldown da rajada no item, sem impedir o escudo de bloquear. */
@Mixin(ItemCooldowns.class)
public abstract class ShieldCooldownMixin {

    /** O que é desenhado no item: o maior entre o cooldown do escudo (machado) e o da rajada. */
    @Inject(method = "getCooldownPercent", at = @At("RETURN"), cancellable = true)
    private void imdd$mostraRajada(ItemStack stack, float partialTick, CallbackInfoReturnable<Float> cir) {
        if (!Cs4Relics.is(stack, Cs4Relics.ESCUDO)) return;
        float rajada = ((ItemCooldowns) (Object) this).getCooldownPercent(Cs4Abilities.marcaDaRajada(), partialTick);
        cir.setReturnValue(Math.max(cir.getReturnValueF(), rajada));
    }

    /** O que impede o uso: só o cooldown normal de escudo (ex.: desativado por machado). */
    @Inject(method = "isOnCooldown", at = @At("HEAD"), cancellable = true)
    private void imdd$continuaBloqueando(ItemStack stack, CallbackInfoReturnable<Boolean> cir) {
        if (!Cs4Relics.is(stack, Cs4Relics.ESCUDO)) return;
        cir.setReturnValue(((ItemCooldowns) (Object) this).getCooldownPercent(new ItemStack(Items.SHIELD), 0.0f) > 0.0f);
    }
}
