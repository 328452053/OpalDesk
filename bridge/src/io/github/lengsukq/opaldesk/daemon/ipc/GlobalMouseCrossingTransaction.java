package io.github.lengsukq.opaldesk.daemon.ipc;

import android.os.Parcel;

import io.github.lengsukq.opaldesk.daemon.compositor.DesktopOwnership;
import io.github.lengsukq.opaldesk.daemon.input.ExternalMouseRouter;
import io.github.lengsukq.opaldesk.daemon.input.GlobalMouseCrossingPolicy.SeamConfig;
import io.github.lengsukq.opaldesk.input.MouseCrossing;

/** WINDOW authorization has already admitted the current renderer. Require a physical wired target too. */
final class GlobalMouseCrossingTransaction {
    private GlobalMouseCrossingTransaction() {}

    interface Grant {
        boolean runIfCurrent(int external, Runnable action);
    }

    static boolean validPayloadSize(int command, int bytes) {
        // GLOBAL_START accepts the original geometry and one optional positioning flag.
        if (command == MouseCrossing.GLOBAL_START) {
            return bytes == 6 * Integer.BYTES || bytes == 7 * Integer.BYTES;
        }
        if (command == MouseCrossing.GLOBAL_POSITION) return bytes == Integer.BYTES;
        return (command == MouseCrossing.GLOBAL_STOP || command == MouseCrossing.GLOBAL_STATUS) && bytes == 0;
    }

    static boolean dispatch(Parcel data, Parcel reply, ExternalMouseRouter router, boolean castActive, Grant grant) {
        if (reply == null || data.dataAvail() < 4 * Integer.BYTES) return false;
        int command = data.readInt(), external = data.readInt(), device = data.readInt();
        String descriptor = data.readString();
        boolean start = command == MouseCrossing.GLOBAL_START;
        if (router == null || descriptor == null || descriptor.isEmpty() || descriptor.length() > 256
                || external <= 0 || device <= 0 || DesktopOwnership.INSTANCE.activePhysicalRendererDisplayId() != external
                || !validPayloadSize(command, data.dataAvail())) {
            reply.writeInt(0);
            return true;
        }
        SeamConfig layout = null;
        if (start) {
            int side = data.readInt(), hostW = data.readInt(), hostH = data.readInt(),
                    extW = data.readInt(), extH = data.readInt(), offsetPx = data.readInt();
            if (!SeamConfig.isValid(external, side, hostW, hostH, extW, extH)) {
                reply.writeInt(0);
                return true;
            }
            layout = new SeamConfig(external, side, hostW, hostH, extW, extH, offsetPx);
        }
        int positioning = data.dataAvail() == 0 ? 0 : data.readInt();
        if (positioning != 0 && positioning != 1) {
            reply.writeInt(0);
            return true;
        }
        int result = router.globalMouseCrossing(command, external, device, descriptor,
                layout, castActive, action -> grant.runIfCurrent(external, action), positioning == 1);
        reply.writeInt(result + 1);
        return true;
    }
}
