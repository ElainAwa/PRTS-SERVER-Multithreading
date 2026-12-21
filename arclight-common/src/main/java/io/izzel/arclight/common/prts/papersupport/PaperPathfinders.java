/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.papersupport;

import com.destroystokyo.paper.entity.Pathfinder;
import com.google.common.base.Preconditions;
import io.izzel.arclight.common.bridge.core.entity.EntityBridge;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.NodeEvaluator;
import net.minecraft.world.level.pathfinder.Path;
import org.bukkit.Location;
import org.bukkit.craftbukkit.v.entity.CraftLivingEntity;
import org.bukkit.craftbukkit.v.entity.CraftMob;
import org.bukkit.entity.LivingEntity;

import java.util.ArrayList;
import java.util.List;

public final class PaperPathfinders {

    private PaperPathfinders() {
    }

    public static Pathfinder get(CraftMob mob) {
        return new HandlePathfinder(mob);
    }

    private static final class HandlePathfinder implements Pathfinder {

        private final CraftMob mob;

        private HandlePathfinder(CraftMob mob) {
            this.mob = mob;
        }

        @Override
        public org.bukkit.entity.Mob getEntity() {
            return this.mob;
        }

        @Override
        public void stopPathfinding() {
            this.navigation().stop();
        }

        @Override
        public boolean hasPath() {
            Path path = this.navigation().getPath();
            return path != null && !path.isDone();
        }

        @Override
        public PathResult getCurrentPath() {
            Path path = this.navigation().getPath();
            return path != null && !path.isDone() ? new HandlePathResult(this.mob, path) : null;
        }

        @Override
        public PathResult findPath(Location location) {
            Preconditions.checkNotNull(location, "Location can not be null");
            Path path = this.navigation().createPath(location.getX(), location.getY(), location.getZ(), 0);
            return path != null ? new HandlePathResult(this.mob, path) : null;
        }

        @Override
        public PathResult findPath(LivingEntity target) {
            Preconditions.checkNotNull(target, "Target can not be null");
            Path path = this.navigation().createPath(((CraftLivingEntity) target).getHandle(), 0);
            return path != null ? new HandlePathResult(this.mob, path) : null;
        }

        @Override
        public boolean moveTo(PathResult path, double speed) {
            Preconditions.checkNotNull(path, "PathResult can not be null");
            Preconditions.checkArgument(
                path instanceof HandlePathResult,
                "PathResult was not created by this pathfinder"
            );
            return this.navigation().moveTo(((HandlePathResult) path).path, speed);
        }

        @Override
        public boolean canOpenDoors() {
            return this.evaluator().canOpenDoors();
        }

        @Override
        public void setCanOpenDoors(boolean canOpenDoors) {
            this.evaluator().setCanOpenDoors(canOpenDoors);
        }

        @Override
        public boolean canPassDoors() {
            return this.evaluator().canPassDoors();
        }

        @Override
        public void setCanPassDoors(boolean canPassDoors) {
            this.evaluator().setCanPassDoors(canPassDoors);
        }

        @Override
        public boolean canFloat() {
            return this.evaluator().canFloat();
        }

        @Override
        public void setCanFloat(boolean canFloat) {
            this.evaluator().setCanFloat(canFloat);
        }

        private PathNavigation navigation() {
            return ((Mob) this.mob.getHandle()).getNavigation();
        }

        private NodeEvaluator evaluator() {
            return this.navigation().getNodeEvaluator();
        }
    }

    private static final class HandlePathResult implements Pathfinder.PathResult {

        private final CraftMob mob;
        private final Path path;

        private HandlePathResult(CraftMob mob, Path path) {
            this.mob = mob;
            this.path = path;
        }

        @Override
        public List<Location> getPoints() {
            List<Location> points = new ArrayList<>(this.path.getNodeCount());
            for (int i = 0; i < this.path.getNodeCount(); i++) {
                points.add(this.toLocation(this.path.getNode(i)));
            }
            return points;
        }

        @Override
        public int getNextPointIndex() {
            return this.path.getNextNodeIndex();
        }

        @Override
        public Location getNextPoint() {
            if (this.path.isDone()) {
                return null;
            }
            return this.toLocation(this.path.getNode(this.path.getNextNodeIndex()));
        }

        @Override
        public Location getFinalPoint() {
            Node point = this.path.getEndNode();
            return point != null ? this.toLocation(point) : null;
        }

        @Override
        public boolean canReachFinalPoint() {
            return this.path.canReach();
        }

        private Location toLocation(Node point) {
            return new Location(
                ((EntityBridge) this.mob.getHandle()).bridge$getBukkitEntity().getWorld(),
                point.x,
                point.y,
                point.z
            );
        }
    }
}
