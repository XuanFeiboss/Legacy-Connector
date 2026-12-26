package net.minecraftforge.fml.common.eventhandler;

/** Forge 1.12.2 {@code Event} shim: cancellation state and result of an event. */
public class Event {
    public enum Result {
        DENY,
        DEFAULT,
        ALLOW
    }

    private boolean canceled;
    private Result result = Result.DEFAULT;

    /** True when the event class carries {@link Cancelable} (Forge checks the annotation at construction). */
    public boolean isCancelable() {
        return getClass().isAnnotationPresent(Cancelable.class);
    }

    public boolean isCanceled() {
        return canceled;
    }

    public void setCanceled(boolean cancel) {
        if (cancel && !isCancelable()) {
            throw new UnsupportedOperationException("Attempted to cancel un-cancelable event");
        }
        canceled = cancel;
    }

    public Result getResult() {
        return result;
    }

    public void setResult(Result result) {
        this.result = result;
    }

    public boolean hasResult() {
        return false;
    }
}
