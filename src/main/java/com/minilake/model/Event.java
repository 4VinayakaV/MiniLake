package com.minilake.model;

import java.util.Objects;

/**
 * The one record type Day 1 knows how to write and read. A real system would let
 * callers define their own schema; MiniLake hard-codes this single shape for now so
 * the storage/timeline/Parquet plumbing can be built and tested without also building
 * a schema registry.
 */
public final class Event {

    private final String eventId;
    private final String userId;
    private final String eventType;
    private final double amount;
    private final long eventTimeMillis;

    public Event(String eventId, String userId, String eventType, double amount, long eventTimeMillis) {
        this.eventId = eventId;
        this.userId = userId;
        this.eventType = eventType;
        this.amount = amount;
        this.eventTimeMillis = eventTimeMillis;
    }

    public String getEventId() {
        return eventId;
    }

    public String getUserId() {
        return userId;
    }

    public String getEventType() {
        return eventType;
    }

    public double getAmount() {
        return amount;
    }

    public long getEventTimeMillis() {
        return eventTimeMillis;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof Event)) return false;
        Event event = (Event) o;
        return Double.compare(amount, event.amount) == 0
                && eventTimeMillis == event.eventTimeMillis
                && Objects.equals(eventId, event.eventId)
                && Objects.equals(userId, event.userId)
                && Objects.equals(eventType, event.eventType);
    }

    @Override
    public int hashCode() {
        return Objects.hash(eventId, userId, eventType, amount, eventTimeMillis);
    }

    @Override
    public String toString() {
        return "Event{eventId='" + eventId + "', userId='" + userId + "', eventType='" + eventType
                + "', amount=" + amount + ", eventTimeMillis=" + eventTimeMillis + '}';
    }
}
