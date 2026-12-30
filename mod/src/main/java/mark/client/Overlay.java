package mark.client;

import arc.Core;
import arc.Events;
import arc.graphics.Color;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.Lines;
import arc.scene.ui.layout.Table;
import mark.core.agent.MarkKernel;
import mark.core.planning.Placement;
import mark.game.AgentSession;
import mindustry.Vars;
import mindustry.game.EventType.Trigger;
import mindustry.gen.Tex;
import mindustry.graphics.Layer;
import mindustry.graphics.Pal;
import mindustry.ui.Styles;

import static mindustry.Vars.tilesize;

/** A small panel with what the agent is doing, and the outline of what it is building. */
final class Overlay {
    private final MarkMod mark;

    Overlay(MarkMod mark) {
        this.mark = mark;
    }

    void install() {
        Vars.ui.hudGroup.fill(root -> {
            root.name = "mark";
            root.bottom().left();
            root.visible(() -> Vars.ui.hudfrag.shown && enabled());
            root.table(Tex.buttonEdge3, this::panel).margin(6);
        });
        Events.run(Trigger.draw, this::drawPlan);
    }

    private static boolean enabled() {
        return Core.settings.getBool(MarkMod.SHOW_OVERLAY, true);
    }

    private void panel(Table table) {
        table.left().defaults().left();
        table.label(this::headline).style(Styles.outlineLabel).row();
        table.label(this::detail).style(Styles.outlineLabel).color(Color.lightGray).fontScale(0.8f).row();
        table.label(this::policy).style(Styles.outlineLabel).color(Color.gray).fontScale(0.6f);
    }

    private CharSequence headline() {
        AgentSession session = mark.session();
        if (session == null) return "[accent]M.A.R.K.[] " + Core.bundle.get("mark.off");
        MarkKernel.Status status = session.kernel().status();
        String state = Core.bundle.get("mark.state." + status.state().name().toLowerCase(java.util.Locale.ROOT));
        return "[accent]M.A.R.K.[] " + state;
    }

    private CharSequence detail() {
        AgentSession session = mark.session();
        String notice = mark.notice();
        if (notice != null) return notice.startsWith("@") ? Core.bundle.get(notice.substring(1)) : notice;
        if (session == null) return Core.bundle.format("mark.hint", mark.toggleKeyCode());
        MarkKernel.Status status = session.kernel().status();
        if (status.goal() == null) {
            return "idle".equals(status.activity()) ? Core.bundle.get("mark.idle") : status.activity();
        }
        return Core.bundle.format("mark.goal", status.goal().toString()) + "\n" + status.activity() + "\n"
            + Core.bundle.format("mark.reason", status.goal().reason());
    }

    private CharSequence policy() {
        AgentSession session = mark.session();
        return session == null ? "" : Core.bundle.format("mark.policy", session.kernel().status().policy());
    }

    private void drawPlan() {
        AgentSession session = mark.session();
        if (session == null || !enabled() || session.kernel().status().blueprint() == null) return;
        Draw.z(Layer.overlayUI);
        Lines.stroke(1f, Pal.accent);
        Draw.alpha(0.35f);
        for (Placement placement : session.kernel().status().blueprint().placements()) {
            float offset = (placement.size() + 1) % 2 * tilesize / 2f;
            float side = placement.size() * tilesize - 1;
            Lines.rect(placement.x() * tilesize + offset - side / 2, placement.y() * tilesize + offset - side / 2,
                side, side);
        }
        Draw.reset();
    }
}
