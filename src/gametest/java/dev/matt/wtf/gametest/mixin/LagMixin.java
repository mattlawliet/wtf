package dev.matt.wtf.gametest.mixin;

import io.netty.channel.ChannelHandlerContext;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.concurrent.TimeUnit;

// WTF_LAG_MS=<n>: every packet the client receives is handled n ms late, in
// order. Stands in for a server on the other side of the world without root
// (tc netem) or a relay. Outbound is left alone: the client predicts its own
// clicks at once either way, so a full round trip of delay on the way in is
// what the client actually experiences.
@Mixin(Connection.class)
public abstract class LagMixin {
    @Unique private static final long WTF_LAG_MS = parseLag();
    @Unique private static final ThreadLocal<Boolean> wtf$replaying = ThreadLocal.withInitial(() -> false);

    @Shadow @Final private PacketFlow receiving;
    @Shadow protected abstract void channelRead0(ChannelHandlerContext ctx, Packet<?> packet);

    @Unique
    private static long parseLag() {
        try { return Long.parseLong(System.getenv().getOrDefault("WTF_LAG_MS", "0")); }
        catch (NumberFormatException e) { return 0; }
    }

    @Inject(method = "channelRead0(Lio/netty/channel/ChannelHandlerContext;Lnet/minecraft/network/protocol/Packet;)V",
            at = @At("HEAD"), cancellable = true)
    private void wtf$lag(ChannelHandlerContext ctx, Packet<?> packet, CallbackInfo ci) {
        if (WTF_LAG_MS <= 0 || receiving != PacketFlow.CLIENTBOUND || wtf$replaying.get()) return;
        // Play phase only. Login and configuration switch the inbound decoder
        // from inside a handler, so a delayed handler lets the next packet be
        // decoded with the old protocol and the join never finishes. Real lag
        // delays decoding as well; this hook sits after it.
        if (!(((Connection) (Object) this).getPacketListener() instanceof ClientGamePacketListener)) return;
        ci.cancel();
        // Same delay for every packet on one event loop: Netty runs equal
        // deadlines in submission order, so ordering is kept.
        ctx.channel().eventLoop().schedule(() -> {
            if (!ctx.channel().isOpen()) return;
            wtf$replaying.set(true);
            try { channelRead0(ctx, packet); } finally { wtf$replaying.set(false); }
        }, WTF_LAG_MS, TimeUnit.MILLISECONDS);
    }
}
