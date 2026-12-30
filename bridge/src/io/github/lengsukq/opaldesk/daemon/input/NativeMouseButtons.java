package io.github.lengsukq.opaldesk.daemon.input;

import android.os.Build;
import android.os.ParcelFileDescriptor;
import android.system.Os;
import android.system.OsConstants;
import android.system.StructStat;

import io.github.lengsukq.opaldesk.daemon.util.BoundedInput;
import io.github.lengsukq.opaldesk.daemon.util.DaemonStorage;

import java.io.File;
import java.io.FileDescriptor;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipFile;

/** Read the eight mouse-button bits from the already admitted, read-only event descriptor. */
final class NativeMouseButtons {
    private static final int MAX_BYTES = 64 * 1024;
    private static boolean attempted;
    private static boolean available;

    private NativeMouseButtons() {}

    static int read(FileDescriptor fd) {
        if (!load()) return -1;
        try (ParcelFileDescriptor duplicate = ParcelFileDescriptor.dup(fd)) {
            return readMask(duplicate.getFd());
        } catch (IOException | RuntimeException | LinkageError unavailable) {
            return -1;
        }
    }

    private static synchronized boolean load() {
        if (attempted) return available;
        attempted = true;
        try {
            String abi = Build.SUPPORTED_ABIS.length == 0 ? "" : Build.SUPPORTED_ABIS[0];
            if (!"arm64-v8a".equals(abi) && !"x86_64".equals(abi)) return false;
            StructStat bin = Os.lstat(DaemonStorage.BIN), jar = Os.lstat(DaemonStorage.JAR);
            if (!OsConstants.S_ISDIR(bin.st_mode) || bin.st_uid != 2000 || (bin.st_mode & 0077) != 0
                    || !OsConstants.S_ISREG(jar.st_mode) || jar.st_uid != 2000
                    || (jar.st_mode & 0022) != 0) return false;
            byte[] bytes;
            try (ZipFile zip = new ZipFile(DaemonStorage.JAR)) {
                var entry = zip.getEntry("native/" + abi + "/libopal_mouse_buttons.so");
                if (entry == null || entry.getSize() < 64 || entry.getSize() > MAX_BYTES) return false;
                try (var in = zip.getInputStream(entry)) {
                    bytes = BoundedInput.readUpTo(in, MAX_BYTES + 1);
                }
                if (bytes.length != entry.getSize()) return false;
            }
            Path file = Files.createTempFile(new File(DaemonStorage.BIN).toPath(), ".opal-mouse-", ".so");
            try {
                Files.write(file, bytes);
                Os.chmod(file.toString(), 0500);
                System.load(file.toAbsolutePath().toString());
                available = true;
            } finally {
                try { Files.deleteIfExists(file); } catch (IOException ignored) {}
            }
        } catch (IOException | android.system.ErrnoException | RuntimeException | LinkageError unavailable) {
            return false;
        }
        return available;
    }

    private static native int readMask(int fd);
}
