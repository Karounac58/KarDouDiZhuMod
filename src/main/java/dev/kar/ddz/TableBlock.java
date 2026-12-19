package dev.kar.ddz;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.BlockHitResult;

final class TableBlock extends Block {
    static final IntegerProperty PART = IntegerProperty.create("part", 0, 8);
    TableBlock(Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(PART, 4));
    }

    static BlockPos part(BlockPos c, int n) { return c.offset(n%3-1, 0, n/3-1); }
    static BlockPos center(BlockPos p, BlockState state) { return part(p, 8-state.getValue(PART)); }

    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) { b.add(PART); }

    @Override public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        var level = ctx.getLevel();
        BlockPos c = ctx.getClickedPos();
        for (int n=0; n<9; n++) {
            var p = part(c,n);
            if (!level.getWorldBorder().isWithinBounds(p) || ctx.getPlayer()!=null && !level.mayInteract(ctx.getPlayer(), p)
                    || (n != 4 && !level.isEmptyBlock(p)) || !level.isEmptyBlock(p.above())
                    || !level.isUnobstructed(defaultBlockState(),p,net.minecraft.world.phys.shapes.CollisionContext.empty())) {
                if (ctx.getPlayer() instanceof ServerPlayer player)
                    player.displayClientMessage(net.minecraft.network.chat.Component.literal("请对准 3×3 空地的中心放置牌桌"), true);
                return null;
            }
        }
        return defaultBlockState();
    }

    @Override public void setPlacedBy(Level level, BlockPos c, BlockState state, LivingEntity placer, ItemStack item) {
        if (!level.isClientSide)
            for (int n=0; n<9; n++) if (n != 4)
                level.setBlock(part(c,n), state.setValue(PART,n), Block.UPDATE_ALL);
    }

    @Override protected void onRemove(BlockState s, Level level, BlockPos pos, BlockState next, boolean moving) {
        super.onRemove(s, level, pos, next, moving);
        if (level.isClientSide || next.is(this)) return;
        BlockPos c = center(pos,s);
        if (pos.equals(c)) {
            Rooms.destroy(level,c);
            for (int n=0; n<9; n++) {
                var p = part(c,n);
                if (level.getBlockState(p).equals(defaultBlockState().setValue(PART,n))) level.removeBlock(p,false);
            }
        } else if (level.getBlockState(c).equals(defaultBlockState())) level.removeBlock(c,false);
    }

    @Override protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (player instanceof ServerPlayer serverPlayer) Rooms.sit(serverPlayer, center(pos,state));
        return InteractionResult.sidedSuccess(level.isClientSide());
    }
}
