package mark.game;

import arc.util.Disposable;
import mark.core.contract.BuildingView;
import mark.core.contract.CoreView;
import mark.core.contract.Observation;
import mark.core.contract.PlayerView;
import mark.core.contract.PowerGridView;
import mark.core.contract.Relation;
import mark.core.contract.RulesView;
import mark.core.contract.SectorView;
import mark.core.contract.Terrain;
import mark.core.contract.TilePos;
import mark.core.contract.UnitView;
import mark.core.contract.WaveView;
import mindustry.Vars;
import mindustry.entities.units.BuildPlan;
import mindustry.game.Rules;
import mindustry.game.Rules.TeamRule;
import mindustry.game.Team;
import mindustry.game.Teams.TeamData;
import mindustry.gen.Building;
import mindustry.gen.Groups;
import mindustry.gen.Player;
import mindustry.gen.Unit;
import mindustry.type.Sector;
import mindustry.world.blocks.ConstructBlock.ConstructBuild;
import mindustry.world.blocks.power.PowerGraph;
import mindustry.world.blocks.storage.CoreBlock.CoreBuild;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static mindustry.Vars.tilesize;

/** Turns the live game into the agent's view of it. This is the only place that decides what the agent may know. */
final class ObservationBuilder implements Disposable {
    /** Share of the price that the game returns by default when a block is demolished. */
    private static final float NORMAL_REFUND = 0.5f;

    private final TerrainScanner terrain = new TerrainScanner();
    final BlockCatalog catalog = new BlockCatalog();

    @Override
    public void dispose() {
        terrain.dispose();
        catalog.dispose();
    }

    Observation build(Player player) {
        Team team = player.team();
        Terrain grid = terrain.snapshot(team);
        List<CoreView> cores = new ArrayList<>();
        int[] stock = new int[Vars.content.items().size];
        int capacity = 0;
        for (CoreBuild core : team.cores()) {
            cores.add(new CoreView(core.tileX(), core.tileY(), core.block.size, core.block.name));
        }
        CoreBuild main = team.core();
        if (main != null) {
            for (int i = 0; i < stock.length; i++) stock[i] = main.items.get(i);
            capacity = main.storageCapacity;
        }
        return new Observation((long) Vars.state.tick, Vars.state.isPaused(), sector(), waves(team), rules(team),
            catalog.items(), catalog.blocks(), grid, cores, stock, capacity, buildings(team), units(team), power(team),
            player(player));
    }

    private static SectorView sector() {
        Sector sector = Vars.state.rules.sector;
        if (sector == null) return new SectorView(false, null, Vars.state.map.name());
        return new SectorView(true, sector.planet.name, sector.preset == null ? "sector-" + sector.id
            : sector.preset.name);
    }

    private static WaveView waves(Team team) {
        Rules rules = Vars.state.rules;
        int visible = Groups.unit.count(unit -> unit.team == rules.waveTeam && !unit.inFogTo(team));
        return new WaveView(rules.waves, Vars.state.wave, rules.waveTimer ? Vars.state.wavetime : -1, visible,
            rules.winWave);
    }

    static RulesView rules(Team team) {
        Rules rules = Vars.state.rules;
        List<String> odd = new ArrayList<>();
        if (rules.infiniteResources || team.rules().infiniteResources) odd.add("infinite resources");
        if (rules.instantBuild) odd.add("instant build");
        if (rules.editor) odd.add("editor");
        if (team.rules().cheat) odd.add("team cheat");
        if (team.rules().fillItems) odd.add("core refills itself");
        if (rules.buildSpeed(team) > 1) odd.add("faster construction");
        if (rules.unitMineSpeed(team) > 1) odd.add("faster hand mining");
        if (rules.buildCostMultiplier < 1) odd.add("cheaper construction");
        if (rules.blockHealth(team) > 1) odd.add("tougher blocks");
        if (rules.unitHealth(team) > 1) odd.add("tougher units");
        if (rules.unitDamage(team) > 1 || rules.blockDamage(team) > 1) odd.add("stronger weapons");
        if (rules.deconstructRefundMultiplier > NORMAL_REFUND) odd.add("generous refunds");
        return new RulesView(rules.fog, rules.buildCostMultiplier, odd);
    }

    /** How hard the match is. It must stay the same from the beginning to the end of an evaluation. */
    static String conditions() {
        Rules rules = Vars.state.rules;
        TeamRule enemy = rules.teams.get(rules.waveTeam);
        String preset = rules.sector == null ? "custom map" : rules.sector.planet.campaignRules.difficulty.name();
        return preset + ", enemy health x" + rules.unitHealthMultiplier * enemy.unitHealthMultiplier + ", enemy blocks x"
            + rules.blockHealthMultiplier * enemy.blockHealthMultiplier + ", enemy production x"
            + enemy.unitBuildSpeedMultiplier + ", wave time x" + rules.objectiveTimerMultiplier + ", fog "
            + (rules.fog ? rules.staticFog ? "on" : "partial" : "off");
    }

    private static List<BuildingView> buildings(Team team) {
        // The game lists the teams present only after its first tick, and never the derelict one.
        Set<TeamData> teams = new LinkedHashSet<>();
        teams.add(team.data());
        teams.add(Team.derelict.data());
        for (TeamData data : Vars.state.teams.present) teams.add(data);
        List<BuildingView> views = new ArrayList<>();
        for (TeamData data : teams) {
            for (Building building : data.buildings) {
                if (building.team == team || !building.inFogTo(team)) views.add(view(building, team));
            }
        }
        return views;
    }

    private static BuildingView view(Building building, Team team) {
        Relation relation = building.team == team ? Relation.OWN
            : building.team == Team.derelict ? Relation.DERELICT : Relation.ENEMY;
        String name = building.block.name;
        boolean constructing = false;
        float progress = 1;
        if (building instanceof ConstructBuild site) {
            constructing = true;
            progress = site.progress;
            if (site.current != null) name = site.current.name;
        }
        // Whoever cannot see the inside of a building must not learn its contents.
        int items = relation == Relation.OWN && building.items != null ? building.items.total() : 0;
        return new BuildingView(building.tileX(), building.tileY(), name, building.block.size, building.rotation,
            relation, constructing, progress, building.healthf(), items);
    }

    private static List<UnitView> units(Team team) {
        List<UnitView> views = new ArrayList<>();
        for (Unit unit : Groups.unit) {
            if (unit.inFogTo(team)) continue;
            views.add(new UnitView(unit.id, unit.type.name, unit.x / tilesize, unit.y / tilesize, unit.healthf(),
                unit.team == team ? Relation.OWN : unit.team == Team.derelict ? Relation.DERELICT : Relation.ENEMY));
        }
        return views;
    }

    private static List<PowerGridView> power(Team team) {
        List<PowerGridView> views = new ArrayList<>();
        Set<PowerGraph> seen = new HashSet<>();
        for (Building building : team.data().buildings) {
            if (building.power == null || !seen.add(building.power.graph)) continue;
            PowerGraph graph = building.power.graph;
            views.add(new PowerGridView(graph.getID(), graph.getPowerProduced() * 60, graph.getPowerNeeded() * 60,
                graph.getBatteryStored(), graph.getTotalBatteryCapacity(), graph.getSatisfaction()));
        }
        return views;
    }

    private static PlayerView player(Player player) {
        Unit unit = player.unit();
        if (player.dead() || unit == null) {
            return new PlayerView(false, null, player.x / tilesize, player.y / tilesize, false, 0, 0, 0, -1, null,
                List.of());
        }
        List<PlayerView.PlanView> plans = new ArrayList<>(unit.plans.size);
        for (BuildPlan plan : unit.plans) {
            plans.add(new PlayerView.PlanView(plan.x, plan.y, plan.rotation,
                plan.breaking || plan.block == null ? null : plan.block.name, plan.stuck));
        }
        return new PlayerView(true, unit.type.name, unit.x / tilesize, unit.y / tilesize, unit.canBuild(),
            unit.type.buildRange / tilesize, unit.type.mineRange / tilesize, Vars.mineTransferRange / tilesize,
            unit.canMine() ? unit.type.mineTier : -1,
            unit.mineTile == null ? null : new TilePos(unit.mineTile.x, unit.mineTile.y), plans);
    }
}
