package dev.diagramforge.platform;

public interface EventHandler {
    void receive(Event event);

    /** Runs in the same local transaction as the outbox status change. */
    default void deliveryFinished(Event event, boolean confirmed) {}
}
