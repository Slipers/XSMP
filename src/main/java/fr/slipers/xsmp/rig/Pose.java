package fr.slipers.xsmp.rig;

import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * La posture d'un modèle à un instant : de combien chaque os tourne, bouge et grossit par rapport à son repos.
 * Les appels s'ajoutent (respiration + marche + coup). Rotations en degrés : +X lève l'avant d'un os (et balance vers
 * l'avant un bras qui pend), +Y tourne vers la gauche du personnage, +Z penche vers sa gauche.
 */
public final class Pose {

    /** Où finit un os : son pivot (en unités du modèle), sa rotation et sa taille. */
    public record Joint(Vector3f pos, Quaternionf rot, float size) {
    }

    private final Skeleton skeleton;
    private final Vector3f[] turn;
    private final Vector3f[] move;
    private final float[] size;

    public Pose(Skeleton skeleton) {
        this.skeleton = skeleton;
        int n = skeleton.bones().size();
        turn = new Vector3f[n];
        move = new Vector3f[n];
        size = new float[n];
        for (int i = 0; i < n; i++) {
            turn[i] = new Vector3f();
            move[i] = new Vector3f();
        }
        clear();
    }

    public Pose clear() {
        for (int i = 0; i < turn.length; i++) {
            turn[i].zero();
            move[i].zero();
            size[i] = 1;
        }
        return this;
    }

    public Pose rot(String bone, double x, double y, double z) {
        turn[skeleton.index(bone)].add((float) x, (float) y, (float) z);
        return this;
    }

    public Pose move(String bone, double x, double y, double z) {
        move[skeleton.index(bone)].add((float) x, (float) y, (float) z);
        return this;
    }

    public Pose size(String bone, double factor) {
        size[skeleton.index(bone)] *= (float) factor;
        return this;
    }

    /** Un mouvement des deux côtés à la fois : {@code <bone>_left} reçoit l'inverse en Y et en Z. */
    public Pose both(String right, String left, double x, double y, double z) {
        return rot(right, x, y, z).rot(left, x, -y, -z);
    }

    /** Ce qu'un os fait dans le repère de son parent : son décalage, sa rotation complète, sa taille. */
    public record Local(Vector3f move, Quaternionf rot, float size) {
    }

    public Local local(String bone) {
        int i = skeleton.index(bone);
        return new Local(new Vector3f(move[i]), new Quaternionf(skeleton.bones().get(i).rest()).mul(Skeleton.euler(turn[i].x, turn[i].y, turn[i].z)), size[i]);
    }

    public Skeleton skeleton() {
        return skeleton;
    }

    /** La place de chaque os, dans le repère du modèle. */
    public Joint[] solve() {
        Joint[] out = new Joint[turn.length];
        for (Skeleton.Bone b : skeleton.bones()) {
            int i = b.index();
            Vector3f at = new Vector3f(b.pos()).add(move[i]);
            Quaternionf q = new Quaternionf(b.rest()).mul(Skeleton.euler(turn[i].x, turn[i].y, turn[i].z));
            float s = size[i];
            if (b.parent() >= 0) {
                Joint p = out[b.parent()];
                p.rot().transform(at.mul(p.size())).add(p.pos());
                q = new Quaternionf(p.rot()).mul(q);
                s *= p.size();
            }
            out[i] = new Joint(at, q, s);
        }
        return out;
    }
}
