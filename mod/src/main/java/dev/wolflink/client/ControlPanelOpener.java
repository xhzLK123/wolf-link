package dev.wolflink.client;

/** Runs on the client thread after chat has finished closing, not inside command dispatch. */
public final class ControlPanelOpener {
    private final Runnable openPanel;
    private boolean requested;

    public ControlPanelOpener(Runnable openPanel) {
        this.openPanel = openPanel;
    }

    public void request() { requested = true; }

    public void tick(boolean inWorld, boolean screenClear) {
        if (!inWorld) {
            cancel();
            return;
        }
        if (!requested || !screenClear) return;
        requested = false;
        openPanel.run();
    }

    public void cancel() { requested = false; }
}
