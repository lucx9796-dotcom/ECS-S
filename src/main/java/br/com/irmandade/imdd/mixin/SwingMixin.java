package br.com.irmandade.imdd.mixin;

import br.com.irmandade.imdd.relic.SpearRelic;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Detecta o clique esquerdo (balançar o braço), inclusive no ar, que não tem evento no Fabric API.
 * O servidor chama LivingEntity#swing(InteractionHand) quando o cliente manda o balanço.
 * Usado pela Relíquia da Lança (clique esquerdo = arremessar). Se o método mudar, só o arremesso deixa de funcionar.
 */
@Mixin(LivingEntity.class)
public abstract class SwingMixin {
    @Inject(method = "swing(Lnet/minecraft/world/InteractionHand;)V", at = @At("HEAD"), require = 0)
    private void imdd$swing(InteractionHand hand, CallbackInfo ci) {
        if ((Object) this instanceof ServerPlayer sp && hand == InteractionHand.MAIN_HAND) {
            SpearRelic.onSwing(sp);
        }
    }
}
