package dev.kar.ddz;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.NoopRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.*;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.HashMap;
import java.util.Map;

import static dev.kar.ddz.Network.*;

@Mod(value = "karddz", dist = Dist.CLIENT)
public final class Client {
    private final Map<Integer, WorldTable> views = new HashMap<>();
    private final TableAudio audio = new TableAudio();
    private WorldTable mine;
    private long dragged;
    private boolean adding;

    public Client(IEventBus bus) {
        bus.addListener((EntityRenderersEvent.RegisterRenderers event) ->
                event.registerEntityRenderer(KarDouDiZhu.CHAIR.get(), NoopRenderer::new));
        Network.clientReceiver = this::receive;
        var events = NeoForge.EVENT_BUS;
        events.addListener(this::render);
        events.addListener(this::mouse);
        events.addListener((ClientTickEvent.Post event) -> tick());
        events.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> {
            audio.leave();
            views.clear();
            mine = null;
        });
        events.addListener((RenderHandEvent event) -> { if (seated()) event.setCanceled(true); });
        events.addListener((RenderHighlightEvent.Block event) -> { if (seated()) event.setCanceled(true); });
        events.addListener((InputEvent.InteractionKeyMappingTriggered event) -> {
            if (seated()) {
                event.setCanceled(true);
                event.setSwingHand(false);
            }
        });
    }

    private boolean seated() {
        var mc = Minecraft.getInstance();
        return mine != null && mc.player != null && mc.player.getVehicle() instanceof Chair;
    }

    private void receive(State state) {
        audio.receive(state);
        if (state.host() < 0) {
            if (views.remove(state.room()) == mine) mine = null;
            return;
        }
        var view = views.computeIfAbsent(state.room(), id -> new WorldTable());
        view.receive(state);
        if (state.self() >= 0) mine = view;
        else if (mine == view) mine = null;
    }

    private void tick() {
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            views.clear();
            mine = null;
        } else {
            views.values().removeIf(v -> {
                if (v.ticks > 0) v.ticks--;
                boolean expired = v.state.self() < 0 && ++v.age > 45;
                boolean wrongLevel = !mc.level.dimension().location().toString().equals(v.state.dimension());
                boolean tooFar = BlockPos.of(v.state.pos()).distToCenterSqr(mc.player.position()) > 256;
                if (expired || wrongLevel || tooFar) {
                    if (v == mine) mine = null;
                    return true;
                }
                return false;
            });
        }
        if (!seated() || mc.screen != null) dragged = 0;
        if (mine == null) audio.leave();
        else if (!mc.isPaused()) audio.tick();
    }

    private void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES || views.isEmpty()) return;
        for (var view : views.values()) view.render(event);
        if (dragged != 0 && seated() && mine.pointed != 0) {
            dragged |= mine.pointed;
            mine.selected = adding ? mine.selected | dragged : mine.selected & ~dragged;
        }
    }

    private void mouse(InputEvent.MouseButton.Pre event) {
        var mc = Minecraft.getInstance();
        if (event.getButton() == 0 && event.getAction() == 0) dragged = 0;
        if (mc.screen != null || !seated() || event.getButton() > 1 || event.getAction() != 1) return;
        event.setCanceled(true);
        if (event.getButton() == 0 && mine.pointed != 0) {
            dragged = mine.pointed;
            mine.selected ^= dragged;
            adding = (mine.selected & dragged) != 0;
            mc.player.playSound(SoundEvents.UI_BUTTON_CLICK.value(),.3f,1.5f);
        } else if (event.getButton() == 1 && mine.control != null) {
            var c = mine.control;
            if (c.button() != null) {
                if (c.button() == Button.PLAY && c.value() == -1 && mine.selected == 0) {
                    notice("请先左键选择手牌");
                    return;
                }
                long value = c.value() == -1 ? mine.selected : c.value();
                PacketDistributor.sendToServer(new Action(mine.state.revision(), c.button(), value));
            } else if (c.value() == 0) {
                mine.selected = 0;
            } else {
                mine.selected = Cards.suggest(mine.state.hand(), mine.state.target());
                if (mine.selected == 0) notice("没有更大的牌，可以选择「不要」");
            }
        }
    }

    static void notice(String text) {
        var p = Minecraft.getInstance().player;
        if (p != null) p.displayClientMessage(Component.literal(text), true);
    }
}
