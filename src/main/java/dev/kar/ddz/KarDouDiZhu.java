package dev.kar.ddz;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.core.registries.Registries;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.DeferredHolder;

@Mod("karddz")
public final class KarDouDiZhu {
    private static final DeferredRegister<EntityType<?>> TYPES = DeferredRegister.create(Registries.ENTITY_TYPE,"karddz");
    static final DeferredHolder<EntityType<?>,EntityType<Chair>> CHAIR = TYPES.register("chair",
            () -> EntityType.Builder.<Chair>of(Chair::new, MobCategory.MISC).sized(.48f,.45f)
                    .noSave().noSummon().clientTrackingRange(8).build("karddz:chair"));

    public KarDouDiZhu(IEventBus bus) {
        var sounds = DeferredRegister.create(Registries.SOUND_EVENT, "karddz");
        for (String name : Clips.catalog()) sounds.register(name, SoundEvent::createVariableRangeEvent);
        sounds.register(bus);
        var blocks = DeferredRegister.createBlocks("karddz");
        var items = DeferredRegister.createItems("karddz");
        var table = blocks.registerBlock("table", TableBlock::new, BlockBehaviour.Properties.of()
                .strength(2.5f).sound(SoundType.WOOD).noOcclusion().pushReaction(PushReaction.BLOCK));
        var item = items.registerSimpleBlockItem(table);
        blocks.register(bus);
        items.register(bus);
        TYPES.register(bus);
        bus.addListener((BuildCreativeModeTabContentsEvent e) -> {
            if (e.getTabKey() == CreativeModeTabs.FUNCTIONAL_BLOCKS) e.accept(item.get());
        });
        bus.addListener(Network::register);
        var events = NeoForge.EVENT_BUS;
        events.addListener(Rooms::commands);
        events.addListener((ServerTickEvent.Post e) -> Rooms.tick(e.getServer()));
        events.addListener((ServerStoppedEvent e) -> Rooms.clear());
        events.addListener((PlayerEvent.PlayerLoggedOutEvent e) -> {
            if (e.getEntity() instanceof ServerPlayer player) Rooms.logout(player);
        });
        events.addListener((PlayerEvent.PlayerLoggedInEvent e) -> {
            if (e.getEntity() instanceof ServerPlayer player) Rooms.login(player);
        });
    }
}
