package dev.kar.ddz;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

final class Chair extends Entity {
    static final int[] DX = {0,1,-1}, DZ = {1,0,0};
    static final float[] ANGLE = {0,90,-90};

    Chair(EntityType<? extends Chair> type, Level level) {
        super(type, level);
        noPhysics = true;
        setInvulnerable(true);
        setNoGravity(true);
    }

    static BlockPos spot(BlockPos center, int i) { return center.offset(2*DX[i],0,2*DZ[i]); }

    static boolean clear(Level level, BlockPos spot) {
        return level.getWorldBorder().isWithinBounds(spot) && level.isEmptyBlock(spot)
                && level.isEmptyBlock(spot.above()) && level.isEmptyBlock(spot.above(2))
                && level.getBlockState(spot.below()).isFaceSturdy(level, spot.below(), net.minecraft.core.Direction.UP);
    }

    static boolean canReach(ServerPlayer player, BlockPos spot) {
        Vec3 dest = Vec3.atBottomCenterOf(spot).add(0,1.55,0);
        return player.getEyePosition().distanceToSqr(dest) < 25
                && player.level().clip(new ClipContext(player.getEyePosition(),dest,ClipContext.Block.COLLIDER,
                        ClipContext.Fluid.NONE,player)).getType() == HitResult.Type.MISS;
    }

    static Chair mount(ServerPlayer player, BlockPos center, int i) {
        if (player.isPassenger() || player.isSleeping() || player.isSpectator() || !player.isAlive()) return null;
        BlockPos at = spot(center, i);
        if (!clear(player.level(), at)) return null;
        Chair chair = new Chair(KarDouDiZhu.CHAIR.get(), player.level());
        chair.setPos(at.getX()+.5, at.getY(), at.getZ()+.5);
        if (!player.level().addFreshEntity(chair)) return null;
        if (!player.startRiding(chair,true)) { chair.discard(); return null; }
        float yaw = 180 - ANGLE[i];
        player.connection.teleport(player.getX(), player.getY(), player.getZ(), yaw, 31);
        player.setYHeadRot(yaw);
        return chair;
    }

    @Override protected void positionRider(Entity rider, Entity.MoveFunction move) {
        move.accept(rider, getX(), getY()+.30, getZ());
    }
    @Override public Vec3 getDismountLocationForPassenger(net.minecraft.world.entity.LivingEntity p) {
        return position();
    }
    @Override public void tick() {
        super.tick();
        if (!level().isClientSide && !isVehicle()) discard();
    }
    @Override protected void defineSynchedData(SynchedEntityData.Builder builder) {}
    @Override protected void readAdditionalSaveData(CompoundTag tag) {}
    @Override protected void addAdditionalSaveData(CompoundTag tag) {}
}
