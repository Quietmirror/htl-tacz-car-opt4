package com.htl.taczaddon.lib.client;

import com.mojang.blaze3d.vertex.*;
import java.util.Arrays;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

// Compile-time declarations only. Build.java retains the actual game-facing
// gather, box intersection, projection, and GL draw methods.
final class ArsenalLightPatch {
    private static final class Box {
        double[] lo, hi;
        boolean receiver;
        float gloss;
        native double entry(double[] ray);
    }
    private Box[] boxes;
    private double[] light, offset, visibility;
    private int[] colors;
    private int count;
    private native boolean gather(ClientLevel level, Vec3 eye);
    private static native void draw(MeshData mesh);
    private static native double project(double d, double near, double far);

    // Keep just one geometric state, no world references and no GPU resources.
    // A cache slot belongs to a box and axis, not its order after frustum culling.
    private static final int SLOTS = 64, GRID = 49;
    private double[] opt$geometry;
    private double[] opt$shadows;
    private int[] opt$faces, opt$pixels, opt$rgb;
    private boolean[] opt$lit;
    private float[] opt$power, opt$u, opt$v;
    private int opt$count, opt$used;
    private double opt$x, opt$y, opt$z, opt$lx, opt$ly, opt$lz;
    private double[] opt$coord, opt$sx, opt$mx;
    private boolean opt$cache;

    private void opt$init() {
        opt$geometry = new double[boxes.length * 7 + 3];
        opt$shadows = new double[SLOTS * GRID];
        opt$faces = new int[boxes.length * 3];
        opt$pixels = new int[SLOTS * GRID];
        opt$rgb = new int[SLOTS];
        opt$lit = new boolean[SLOTS];
        opt$power = new float[SLOTS];
        opt$u = new float[7];
        opt$v = new float[7];
        opt$coord = new double[]{0d,1d/6d,2d/6d,3d/6d,4d/6d,5d/6d,1d};
        opt$sx = new double[7];
        opt$mx = new double[7];
    }

    // Fully validate current gather results, including glass, shapes, changing
    // materials and world edits, before reusing a previous visibility field.
    private void opt$prepare(Vec3 eye) {
        if (opt$geometry == null) opt$init();
        // Moving: do not copy the snapshot or grids when they will not be used.
        // The old snapshot is always checked in full when motion stops.
        opt$cache = eye.x==opt$x && eye.y==opt$y && eye.z==opt$z
            && light[0]==opt$lx && light[1]==opt$ly && light[2]==opt$lz;
        if (!opt$cache) {
            opt$x=eye.x; opt$y=eye.y; opt$z=eye.z;
            opt$lx=light[0]; opt$ly=light[1]; opt$lz=light[2];
            return;
        }
        double[] prev = opt$geometry;
        boolean same = count == opt$count && prev[0] == light[0] && prev[1] == light[1] && prev[2] == light[2];
        prev[0] = light[0]; prev[1] = light[1]; prev[2] = light[2];
        for (int i = 0, o = 3; i < count; i++, o += 7) {
            Box b = boxes[i];
            double[] lo = b.lo, hi = b.hi;
            double gloss = b.receiver ? b.gloss : -1d;
            if (same && prev[o] == lo[0] && prev[o+1] == lo[1] && prev[o+2] == lo[2]
                && prev[o+3] == hi[0] && prev[o+4] == hi[1] && prev[o+5] == hi[2]
                && prev[o+6] == gloss) continue;
            same = false;
            prev[o] = lo[0]; prev[o+1] = lo[1]; prev[o+2] = lo[2];
            prev[o+3] = hi[0]; prev[o+4] = hi[1]; prev[o+5] = hi[2];
            prev[o+6] = gloss;
        }
        if (!same) {
            Arrays.fill(opt$faces, 0, count * 3, 0);
            opt$count = count;
            opt$used = 0;
        }
    }

    // Clip both shadow cones in a single pass. Both apply min to the same
    // visibility grid, so their order is immaterial. Skip boxes entirely
    // outside the slab or outside both cones' bounds, never skip the gather.
    private boolean opt$occlusion(Box b, int a,int u,int v,int sign,double plane,double h,double s,double t) {
        double eyeH = -plane * sign, range = Math.max(eyeH,h);
        double lu = light[u], lv = light[v], x = b.lo[u], y = b.lo[v];
        double minU = Math.min(x, Math.min(0d,lu)), maxU = Math.max(x+1d, Math.max(0d,lu));
        double minV = Math.min(y, Math.min(0d,lv)), maxV = Math.max(y+1d, Math.max(0d,lv));
        for (int i=0; i<count; i++) {
            Box o = boxes[i];
            double far = sign>0 ? o.hi[a]-plane : plane-o.lo[a];
            if (far<=1e-7) continue;
            double near = sign>0 ? o.lo[a]-plane : plane-o.hi[a];
            if (near>=range) continue;
            // Retain touching boundaries for the game's own epsilon test.
            if (o.lo[u]>maxU || o.hi[u]<minU || o.lo[v]>maxV || o.hi[v]<minV) continue;
            if (near<h && !opt$projectBox(o,u,v,near,far,h,s,t,lu,lv)) return false;
            if (near<eyeH && !opt$projectBox(o,u,v,near,far,eyeH,-x,-y,0d,0d)) return false;
        }
        return true;
    }

    private boolean opt$projectBox(Box o,int u,int v,double near,double far,
                                   double h,double s,double t,double ox,double oy) {
        double p = h/(h-Math.max(0d,near)), q = h/Math.max(1e-7,h-far);
        double x0 = s + project(o.lo[u]-ox,p,q), x1 = s - project(ox-o.hi[u],p,q);
        if (x0>=0.9999999d || x1<=1e-7) return true;
        double y0 = t + project(o.lo[v]-oy,p,q), y1 = t - project(oy-o.hi[v],p,q);
        if (y0>=0.9999999d || y1<=1e-7) return true;
        if (x0<=0d && y0<=0d && x1>=1d && y1>=1d) return false;
        x0*=6d; x1*=6d; y0*=6d; y1*=6d;
        for (int row=0;row<=6;row++) {
            double dy=Math.max(y0-row,row-y1);
            if (dy>=2d) continue;
            for (int col=0;col<=6;col++) {
                double dx=Math.max(x0-col,col-x1);
                int k=row*7+col;
                visibility[k]=Math.min(visibility[k],Math.max(0d,Math.max(dx,dy)-1d));
            }
        }
        return true;
    }

    // Each x-distance occurs seven times in a face. Keep the original double
    // grouping and rounding, but compute these distances only once per column.
    private boolean opt$shade(double h,double s,double t,int rgb,double power,Box b,int u,int v,double eyeH) {
        final double limit=1.85d*1.85d;
        double ratio=eyeH/(eyeH+h), mx=light[u]*ratio-b.lo[u], my=light[v]*ratio-b.lo[v];
        double gloss=b.gloss, drop=(5d+11d*gloss)/(.8d+h);
        double r=rgb>>16, g=(rgb>>8)&255, blue=rgb&255;
        double[] grid=opt$coord, sx=opt$sx, shine=opt$mx;
        for (int x=0;x<=6;x++) {
            double d=s-grid[x], m=mx-grid[x];
            sx[x]=h*h+d*d; shine[x]=m*m;
        }
        int any=0;
        for(int y=0,k=0;y<=6;y++) {
            double d=t-grid[y], m=my-grid[y], sy=d*d, ry=m*m;
            for(int x=0;x<=6;x++,k++) {
                double radius=sx[x]+sy;
                if(radius>=limit || visibility[k]==0d){colors[k]=0;continue;}
                double loss=1d-radius/limit;
                double f=power*visibility[k]*(loss*loss)*(h+.11d)/(Math.sqrt(radius+.048d)+.11d)/(1d+.52d*radius);
                if(gloss>0d) {
                    double highlight=1d+(shine[x]+ry)*drop;
                    f*=1d+gloss*(1.93d/(highlight*highlight)-.16d);
                }
                if(f>.58d) f=.58d+.3d*(f-.58d)/(f-.28d);
                int pixel=((int)(r*f+.5d)<<16)|((int)(g*f+.5d)<<8)|(int)(blue*f+.5d);
                colors[k]=pixel;
                any|=pixel;
            }
        }
        return any!=0;
    }

    private boolean opt$face(int face, Box b, int a,int u,int v,int sign, double plane,
                             double h,double s,double t,int rgb,float power) {
        if(!opt$cache) {
            Arrays.fill(visibility,1d);
            return opt$occlusion(b,a,u,v,sign,plane,h,s,t)
                && opt$shade(h,s,t,rgb,power,b,u,v,Math.abs(plane));
        }
        // 0 is unknown, -1 is fully obstructed. A failed cache admission only
        // costs a recomputation. It must never discard geometry.
        int slot = opt$faces[face] - 1;
        if (slot == -2) return false;
        if (slot >= 0) {
            if (opt$rgb[slot] == rgb && opt$power[slot] == power) {
                if (!opt$lit[slot]) return false;
                System.arraycopy(opt$pixels, slot * GRID, colors, 0, GRID);
                return true;
            }
            System.arraycopy(opt$shadows, slot * GRID, visibility, 0, GRID);
        } else {
            Arrays.fill(visibility, 1d);
            if (!opt$occlusion(b,a,u,v,sign,plane,h,s,t)) {
                opt$faces[face] = -1;
                return false;
            }
            if (opt$used < SLOTS) {
                slot = opt$used++;
                System.arraycopy(visibility, 0, opt$shadows, slot * GRID, GRID);
            }
        }
        boolean lit = opt$shade(h,s,t,rgb,power,b,u,v,Math.abs(plane));
        if (slot >= 0) {
            if (lit) System.arraycopy(colors, 0, opt$pixels, slot * GRID, GRID);
            opt$lit[slot] = lit;
            opt$rgb[slot] = rgb; opt$power[slot] = power;
            opt$faces[face] = slot + 1;
        }
        return lit;
    }

    private static void opt$put(BufferBuilder out, Matrix4f view, int a, float p, float u, float v, int color) {
        float x = a == 0 ? p : a == 1 ? v : u;
        float y = a == 0 ? u : a == 1 ? p : v;
        float z = a == 0 ? v : a == 1 ? u : p;
        out.addVertex(view, x, y, z).setColor(0xff000000 | color);
    }

    private void opt$quadGrid(BufferBuilder out, Matrix4f view, int a, float p, double u0, double v0, int sign) {
        float[] us = opt$u, vs = opt$v;
        for (int j=0; j<7; j++) {
            double d = opt$coord[j];
            us[j] = (float)(u0 + d); vs[j] = (float)(v0 + d);
        }
        int[] c = colors;
        for (int y=0; y<6; y++) {
            float v = vs[y], nextV = vs[y+1];
            for (int x=0; x<6; x++) {
                int k = 7*y+x;
                int tl = c[k], tr = c[k+1], bl = c[k+7], br = c[k+8];
                if ((tl|tr|bl|br) == 0) continue;
                float u = us[x], nextU = us[x+1];
                opt$put(out,view,a,p,u,v,tl);
                if (sign > 0) opt$put(out,view,a,p,nextU,v,tr);
                else opt$put(out,view,a,p,u,nextV,bl);
                opt$put(out,view,a,p,nextU,nextV,br);
                if (sign > 0) opt$put(out,view,a,p,u,nextV,bl);
                else opt$put(out,view,a,p,nextU,v,tr);
            }
        }
    }

    void render(ClientLevel world, Matrix4f view, Vec3 eye, int rgb, float power, double dx, double dy, double dz) {
        offset[0]=dx; offset[1]=dy; offset[2]=dz;
        if (!gather(world,eye)) return;
        double reach = 1d;
        for (int i=0; i<count; i++) {
            double hit = boxes[i].entry(offset);
            if (hit <= 1e-7) return;
            reach = Math.min(reach, Math.max(0d, hit-0.3d));
        }
        light[0]=dx*reach; light[1]=dy*reach; light[2]=dz*reach;
        opt$prepare(eye);
        BufferBuilder out = null;
        int emitted = 0;
        double vx = view.m02(), vy = view.m12(), vz = view.m22();
        for (int i=0; i<count && emitted<32; i++) {
            Box b = boxes[i];
            if (!b.receiver) continue;
            double[] lo = b.lo;
            if (vx*(lo[0]+0.5) + vy*(lo[1]+0.5) + vz*(lo[2]+0.5) > 0.867) continue;
            for (int a=0; a<3 && emitted<32; a++) {
                int sign = light[a]>b.hi[a] ? 1 : -1;
                double plane = sign>0 ? b.hi[a] : lo[a];
                double h = (light[a]-plane)*sign;
                if (h<=1e-7 || h>=1.85d || plane*sign>=-0.05d) continue;
                int u = (a+1)%3, v = (a+2)%3;
                double s = light[u]-lo[u], t = light[v]-lo[v];
                double du = Math.max(0d, Math.max(-s, s-1d)), dv = Math.max(0d, Math.max(-t, t-1d));
                if (h*h+du*du+dv*dv>=1.85d*1.85d) continue;
                if (!opt$face(3*i+a,b,a,u,v,sign,plane,h,s,t,rgb,power)) continue;
                if (out == null) out = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
                emitted++;
                opt$quadGrid(out,view,a,(float)(plane+sign*0.001d),lo[u],lo[v],sign);
            }
        }
        if (out != null) draw(out.buildOrThrow());
    }
}
