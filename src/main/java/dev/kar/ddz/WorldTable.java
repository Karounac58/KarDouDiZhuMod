package dev.kar.ddz;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

import java.util.ArrayList;
import java.util.List;

import static dev.kar.ddz.Game.Phase.*;
import static dev.kar.ddz.Network.*;

/** All distances and ray hits are relative to the table, independent of camera rotation or GUI scale. */
final class WorldTable {
    private static final int PAPER = 0xfffffae8, GOLD = 0xffffd16a, INK = 0xff191d2a,
            RED = 0xffba2938, DARK = 0xff092c29, MINT = 0xffa8f6d3;
    private static final int[][] SUITS = {
        {8,28,62,127,127,42,28}, {54,127,127,127,62,28,8},
        {28,28,8,127,127,42,28}, {8,28,62,127,62,28,8}
    };

    record Control(String text, Button button, int value, boolean enabled) {}

    State state;
    long selected, pointed;
    int ticks, age;
    Control control;
    private final List<Control> controls = new ArrayList<>();
    private List<Integer> cards, played, kitty;
    private PoseStack pose;
    private Camera camera;
    private MultiBufferSource.BufferSource buffers;
    private Vec3 center;
    private float hitX, hitY, rayX, rayY;
    private int view;

    void receive(State s) {
        if (state == null || s.hand() != state.hand() || s.phase() != state.phase()) selected = 0;
        state = s;
        age = 0;
        ticks = s.ticks();
        control = null;
        pointed = 0;
        cards = Cards.ids(s.hand());
        played = Cards.ids(s.last());
        kitty = Cards.ids(s.kitty());
        if (!s.notice().isEmpty()) Client.notice(s.notice());
        controls.clear();
        if (s.self() < 0) return;
        boolean mine = s.turn() == s.self();
        switch (s.phase()) {
            case WAIT -> {
                if (s.host() == s.self()) controls.add(new Control("机器人补位", Button.BOTS, 0, true));
            }
            case BID -> {
                for (int i=0; i<4; i++)
                    controls.add(new Control(i==0 ? "不叫" : i+" 分", Button.BID, i, mine && (i==0 || i>s.bid())));
            }
            case PLAY -> {
                controls.add(new Control("不要", Button.PLAY, 0, mine && s.last()!=0));
                controls.add(new Control("重选", null, 0, true));
                controls.add(new Control("提示", null, 1, mine));
                controls.add(new Control("出牌", Button.PLAY, -1, mine));
            }
            case END -> {
                boolean ready = s.seats()[s.self()].action().equals("已准备");
                controls.add(new Control(ready ? "已准备" : "再来一局", Button.READY, 0, !ready));
            }
        }
    }

    void render(RenderLevelStageEvent e) {
        pose = e.getPoseStack();
        camera = e.getCamera();
        center = Vec3.atBottomCenterOf(BlockPos.of(state.pos()));
        var mc = Minecraft.getInstance();
        if (!(mc.level.getBlockState(BlockPos.of(state.pos())).getBlock() instanceof TableBlock)) return;
        buffers = mc.renderBuffers().bufferSource();
        pointed = 0;
        control = null;
        Vec3 delta = camera.getPosition().subtract(center);
        view = state.self() >= 0 ? state.self() : Math.abs(delta.x) > Math.abs(delta.z)
                ? (delta.x > 0 ? 1 : 2) : delta.z > 0 ? 0 : 3;
        for (int i=0; i<3; i++) {
            if (i != state.self()) opponent(i);
        }
        publicCards();
        if (state.self() >= 0) {
            hand();
            buttons();
        }
        buffers.endBatch();
    }

    // Local plane units are centimetres. The very same orthonormal basis drives rendering and picking.
    private void plane(int seat, double radial, double y, float tilt) {
        float yaw = seat == 3 ? 180 : Chair.ANGLE[seat];
        double a = Math.toRadians(yaw), b = Math.toRadians(tilt);
        Vec3 out = new Vec3(Math.sin(a),0,Math.cos(a));
        Vec3 origin = center.add(out.scale(radial)).add(0,y,0);
        Vec3 rel = origin.subtract(camera.getPosition());
        pose.pushPose();
        pose.translate(rel.x,rel.y,rel.z);
        pose.mulPose(Axis.YP.rotationDegrees(yaw));
        pose.mulPose(Axis.XN.rotationDegrees(tilt));
        pose.scale(.01f,-.01f,.01f);
        Vec3 normal = out.scale(Math.cos(b)).add(0,Math.sin(b),0);
        Vec3 ray = new Vec3(camera.getLookVector());
        double dot = ray.dot(normal);
        hitX = hitY = Float.NaN;
        if (dot >= -.001) return;
        double distance = rel.dot(normal) / dot;
        if (distance < 0 || distance > 4) return;
        Vec3 hit = ray.scale(distance).subtract(rel);
        Vec3 right = new Vec3(out.z,0,-out.x);
        Vec3 down = out.scale(Math.sin(b)).add(0,-Math.cos(b),0);
        hitX = (float)(100 * hit.dot(right));
        hitY = (float)(100 * hit.dot(down));
        rayX = (float)(ray.dot(right)/dot);
        rayY = (float)(ray.dot(down)/dot);
    }

    private void rect(float x, float y, float w, float h, float z, int color) {
        var matrix = pose.last().pose();
        var buf = buffers.getBuffer(RenderType.debugQuads());
        buf.addVertex(matrix,x,y,z).setColor(color);
        buf.addVertex(matrix,x,y+h,z).setColor(color);
        buf.addVertex(matrix,x+w,y+h,z).setColor(color);
        buf.addVertex(matrix,x+w,y,z).setColor(color);
    }

    private void label(String value, float x, float y, float z, float scale, int color) {
        var font = Minecraft.getInstance().font;
        pose.pushPose();
        pose.translate(x,y,z);
        pose.scale(scale,scale,scale);
        font.drawInBatch(value,-font.width(value)*.5f,-4f,color,false,pose.last().pose(),buffers,
                Font.DisplayMode.NORMAL,0, LightTexture.FULL_BRIGHT);
        pose.popPose();
    }

    private void plaque(String value, float x, float y, float w, float h, float size, int color) {
        rect(x-w/2,y-h/2,w,h,0,0xffa77b47);
        rect(x-w/2+.7f,y-h/2+.7f,w-1.4f,h-1.4f,.08f,DARK);
        label(value,x,y,.18f,Math.min(size,(w-4)/Math.max(1,Minecraft.getInstance().font.width(value))),color);
    }

    private void card(int id, float x, float y, float z, float scale, boolean raised, boolean hover) {
        pose.pushPose();
        pose.translate(x,y,z);
        pose.scale(scale,scale,1);
        rect(0,0,22,32,0,hover ? 0xff4ee5de : raised ? GOLD : 0xff594637);
        rect(.65f,.65f,20.7f,30.7f,.05f,raised ? 0xffffdd89 : PAPER);
        if (id < 0) {
            rect(1.5f,1.5f,19,29,.1f,0xff7d2532);
            rect(3,3,16,26,.15f,GOLD);
            rect(3.6f,3.6f,14.8f,24.8f,.2f,0xff902837);
            label("◆",11,16,.24f,1.1f,GOLD);
        } else {
            int ink = id%2 == 0 ? INK : RED;
            if (id >= 52) {
                label(id==52 ? "小" : "大",5,6,.12f,.82f,ink);
                label("王",5,15,.12f,.82f,ink);
            } else {
                label(Cards.LABEL[Cards.rank(id)],5,5.6f,.12f,.77f,ink);
                int[] mask = SUITS[id%4];
                for (int row=0; row<7; row++)
                    for (int col=0; col<7; col++)
                        if ((mask[row] & (1<<col)) != 0) rect(1.7f+col*.91f,11+row*.91f,.94f,.94f,.13f,ink);
                rect(2,27,6,.8f,.1f,ink);
            }
            if (hover) rect(.6f,.6f,20.8f,1.25f,.2f,0xff119689);
        }
        pose.popPose();
    }

    private void hand() {
        if (cards.isEmpty() || state.phase() == END) return;
        plane(view,1.04,1.227,34);
        float step = Math.min(16,174f/Math.max(1,cards.size()-1));
        float start = -((cards.size()-1)*step + 22)/2;
        int hovered = -1;
        if (state.phase() == PLAY) {
            for (int i=cards.size()-1; i>=0; i--) {
                float x = start+i*step, y = (selected & (1L<<cards.get(i))) != 0 ? -22 : -16;
                float tx = hitX+rayX*i*.22f, ty = hitY+rayY*i*.22f;
                if (tx >= x && tx < x+22 && ty >= y && ty < y+32) {
                    hovered = i;
                    pointed = 1L<<cards.get(i);
                    break;
                }
            }
        }
        for (int i=0; i<cards.size(); i++) {
            int id = cards.get(i);
            boolean up = (selected & (1L<<id)) != 0;
            card(id,start+i*step,up ? -22 : -16,i*.22f,1,up,hovered==i);
        }
        pose.popPose();
    }

    private void buttons() {
        if (controls.isEmpty()) return;
        plane(view,1.37,1.123,51);
        float w = controls.size()==1 ? 63 : 29;
        for (int i=0; i<controls.size(); i++) {
            Control c = controls.get(i);
            float x = (i-(controls.size()-1)*.5f)*(w+2);
            boolean hover = c.enabled && Math.abs(hitX-x) < w/2 && Math.abs(hitY) < 7.5;
            if (hover) control = c;
            boolean main = i == controls.size()-1 && c.enabled;
            rect(x-w/2,-7.5f,w,15,0,hover ? PAPER : c.enabled ? GOLD : 0xff7a877a);
            rect(x-w/2+.7f,-6.8f,w-1.4f,13.6f,.1f,hover ? MINT : main ? GOLD : DARK);
            label(c.text,x,0,.2f,1.01f,hover || main ? DARK : c.enabled ? PAPER : 0xff749389);
        }
        pose.popPose();
    }

    private String role(int i) {
        return state.landlord()<0 ? "" : state.landlord()==i ? "地主 " : "农民 ";
    }

    private void opponent(int i) {
        Seat s = state.seats()[i];
        // The inward-facing side of each rack shows backs only, even to a spectator behind it.
        int inward = i==0 ? 3 : i==1 ? 2 : 1;
        plane(inward,-1.32,1.18,0);
        int n = Math.min(s.count(),10);
        for (int j=0; j<n; j++) card(-1,(j-(n-1)*.5f)*6-8,-12,j*.28f,.74f,false,false);
        pose.popPose();
        String status = state.phase()==END ? (s.score()>0?"+":"")+s.score()+" 分"
                : state.phase()==WAIT ? (s.name().equals("空位")?"右键入座":"已入座") : s.count()+" 张 "+s.action();
        plane(inward,-1.32,1.44,0);
        plaque(role(i)+s.name()+"  "+status,0,0,110,15,1.1f,i==state.turn()?GOLD:PAPER);
        pose.popPose();
    }

    private void publicCards() {
        // Leave the opposite seat visible. At the two side seats the empty north edge is off-centre.
        int side = view==1 ? 1 : view==2 ? -1 : 0;
        if (!played.isEmpty()) {
            plane(view,-.12,1.125,54);
            float step = Math.min(21,166f/Math.max(1,played.size()-1));
            for (int i=0; i<played.size(); i++)
                card(played.get(i),(i-(played.size()-1)*.5f)*step-10,-15,i*.23f,.94f,false,false);
            pose.popPose();
        }
        if (state.phase()!=WAIT) {
            plane(view,-.42,1.465,22);
            for (int i=0; i<3; i++) card(kitty.isEmpty()?-1:kitty.get(i),side*102+i*19-27,-13,0,.8f,false,false);
            pose.popPose();
        }
        String message = switch(state.phase()) {
            case WAIT -> "#"+state.room()+"  ·  等待入座，三人到齐开局";
            case BID, PLAY -> (state.self()==state.turn() ? "轮到你" : state.seats()[state.turn()].name())
                    +(state.phase()==BID ? "叫分" : "出牌")+"  "+((ticks+19)/20)+" 秒";
            case END -> (state.winner()==state.landlord() ? "地主胜" : "农民胜")
                    +(state.spring()?"  翻倍":"")+(state.self()<0?"":"  得分 "+state.seats()[state.self()].score());
        };
        plane(view,-.28,1.914,5);
        plaque(message,side*96,0,side==0 ? 156 : 123,18,1.35f,GOLD);
        String detail = state.phase()==WAIT ? "左键选牌   右键操作   Shift 离座"
                : "底分 "+state.bid()+" × "+state.multiplier()
                +(state.self()<0?"":"   "+role(state.self())+cards.size()+" 张")
                +(state.target()==null ? "" : "   "+state.target().kind().label);
        plaque(detail,side*96,16,side==0 ? 150 : 120,14,1.04f,MINT);
        pose.popPose();
    }
}
