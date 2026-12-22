package vi.modid.crystalhollows;

/**
 * Which of two door guardians is on the right for someone facing the door from outside. Flat (x/z) maths only.
 * "Forward" is the straight-through-the-door direction: perpendicular to the line between the guards, pointing
 * away from the side the player is on. Minecraft's right of forward (dx, dz) is (-dz, dx).
 */
final class RightHand {
    private RightHand() {}

    /**
     * @param lookX look direction, only used when the player stands level with the guards
     * @return 0 if guard A is the right-hand one, 1 if guard B is, -1 if it cannot be told
     */
    static int pick(double ax, double az, double bx, double bz, double px, double pz, double lookX, double lookZ) {
        double ux = bx - ax, uz = bz - az;
        double len = Math.hypot(ux, uz);
        if (len < 1e-3) return -1;
        double nx = -uz / len, nz = ux / len; // one of the two door normals
        double side = (px - (ax + bx) / 2) * nx + (pz - (az + bz) / 2) * nz;
        double sign = Math.abs(side) >= 0.5 ? -Math.signum(side) : Math.signum(lookX * nx + lookZ * nz);
        if (sign == 0) return -1;
        double rx = -nz * sign, rz = nx * sign;
        return ux * rx + uz * rz > 0 ? 1 : 0;
    }

    /** A sample worth locking the choice on: 3 to 25 blocks out, in front of the door and looking at it. */
    static boolean goodSample(double ax, double az, double bx, double bz, double px, double pz, double lookX, double lookZ) {
        double ux = bx - ax, uz = bz - az;
        double len = Math.hypot(ux, uz);
        if (len < 1e-3) return false;
        double dx = (ax + bx) / 2 - px, dz = (az + bz) / 2 - pz;
        double dist = Math.hypot(dx, dz);
        if (dist < 3 || dist > 25) return false;
        double along = Math.abs((dx * ux + dz * uz) / len);
        double out = Math.abs((dz * ux - dx * uz) / len);
        if (out < 2 || along > out) return false;
        double look = Math.hypot(lookX, lookZ);
        return look > 1e-3 && (dx * lookX + dz * lookZ) / (dist * look) >= 0.7;
    }
}
