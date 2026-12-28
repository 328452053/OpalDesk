package io.github.lengsukq.opaldesk.daemon.input;

/** One explicit lease for a currently attached descriptor and a physical workspace. Never persisted. */
final class CompositePeripheralSelection {
    static final int KEEP = -2;
    static final int NONE = -1;
    private int id = NONE;
    private String descriptor;
    private int display = NONE;
    private String uniqueId;

    int id() { return id; }
    String descriptor() { return descriptor; }
    int display() { return display; }

    boolean select(int id, String descriptor, int display, String uniqueId) {
        if (this.id != NONE || id <= 0 || !BetaPeripheralPolicy.validDescriptor(descriptor)
                || !BetaPeripheralPolicy.hasPhysicalGlobalTarget(display, uniqueId)) return false;
        this.id = id;
        this.descriptor = descriptor;
        this.display = display;
        this.uniqueId = uniqueId;
        return true;
    }

    boolean matches(int id, String descriptor, int display, String uniqueId) {
        return this.id > 0 && this.id == id && this.display == display
                && this.descriptor.equals(descriptor) && this.uniqueId.equals(uniqueId);
    }

    void clear() {
        id = NONE;
        descriptor = null;
        display = NONE;
        uniqueId = null;
    }
}
