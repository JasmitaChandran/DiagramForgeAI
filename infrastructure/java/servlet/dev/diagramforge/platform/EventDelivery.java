package dev.diagramforge.platform;

import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

@Component
@Profile("platform")
class EventDelivery {
    private static final Logger log = LoggerFactory.getLogger(EventDelivery.class);
    private static final int MAX_ATTEMPTS = 6;
    private final JdbcClient db;
    private final TransactionTemplate transactions;
    private final RabbitTemplate rabbit;
    private final ObjectMapper json;
    private final EventHandler handler;

    EventDelivery(JdbcClient db, TransactionTemplate transactions, RabbitTemplate rabbit,
                  ObjectMapper json, EventHandler handler) {
        this.db = db;
        this.transactions = transactions;
        this.rabbit = rabbit;
        this.json = json;
        this.handler = handler;
    }

    private record Pending(UUID id, String body, int attempts) {}

    @Scheduled(fixedDelayString = "${OUTBOX_POLL_MS:400}")
    void publishBatch() {
        // Each transaction owns a single row. Competing replicas skip locked rows.
        for (int i = 0; i < 16; i++) {
            Boolean found = transactions.execute(status -> db.sql("""
                    select event_id as id, body::text as body, attempts from event_outbox
                    where published_at is null and parked_at is null and available_at <= now()
                    order by available_at limit 1 for update skip locked
                    """).query(Pending.class).optional().map(this::publish).orElse(false));
            if (!Boolean.TRUE.equals(found)) break;
        }
    }

    private boolean publish(Pending pending) {
        Event event;
        try {
            event = json.readValue(pending.body(), Event.class);
            if (!pending.id().equals(event.eventId())) throw new IllegalArgumentException("Mismatched event ID");
        } catch (tools.jackson.core.JacksonException | IllegalArgumentException invalid) {
            // Do not let one unreadable legacy row prevent dispatch of later events.
            db.sql("update event_outbox set parked_at=now() where event_id=?").param(pending.id()).update();
            log.error("Parked malformed outbox row {}", pending.id());
            return true;
        }
        var confirm = new CorrelationData();
        var message = MessageBuilder.withBody(json.writeValueAsBytes(event))
                .setContentType("application/json").setMessageId(pending.id().toString())
                .setCorrelationId(event.correlationId()).setDeliveryMode(MessageDeliveryMode.PERSISTENT).build();
        boolean delivered;
        try {
            rabbit.send(BrokerTopology.EXCHANGE, event.eventType().name(), message, confirm);
            delivered = confirm.getFuture().get(3, TimeUnit.SECONDS).ack() && confirm.getReturned() == null;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Publisher interrupted", interrupted);
        } catch (Exception failure) {
            delivered = false;
        }
        int attempts = pending.attempts() + 1;
        if (delivered) {
            db.sql("update event_outbox set attempts=?, published_at=now() where event_id=?")
                    .params(attempts, pending.id()).update();
            handler.deliveryFinished(event, true);
        } else {
            boolean parked = attempts >= MAX_ATTEMPTS;
            db.sql("""
                    update event_outbox set attempts=?, available_at=now()+make_interval(secs => ?),
                    parked_at=case when ? then now() end where event_id=?
                    """).params(attempts, 1 << (attempts - 1), parked, pending.id()).update();
            if (parked) handler.deliveryFinished(event, false);
            log.warn("Unconfirmed event {} correlation={} attempt={} parked={}",
                    pending.id(), event.correlationId(), attempts, parked);
        }
        return true;
    }

    @RabbitListener(queues = "df.${spring.application.name}.v1")
    public void consume(Message message) {
        if (message.getBody().length > 262144) throw new IllegalArgumentException("Oversized event");
        Event event = json.readValue(message.getBody(), Event.class);
        if (!event.eventType().name().equals(message.getMessageProperties().getReceivedRoutingKey())) {
            throw new IllegalArgumentException("Mismatched routing key");
        }
        try (var ignored = MDC.putCloseable("correlationId", event.correlationId())) {
            transactions.executeWithoutResult(tx -> {
                int inserted = db.sql("""
                        insert into event_inbox(event_id,event_type,project_id,correlation_id)
                        values(?,?,?,?) on conflict(event_id) do nothing
                        """).params(event.eventId(), event.eventType().name(), event.projectId(),
                                event.correlationId()).update();
                if (inserted == 1) handler.receive(event);
            });
            // Container AUTO ack follows the database commit. Replay after a crash is harmless.
            log.info("Received {} event={} correlation={}", event.eventType(), event.eventId(), event.correlationId());
        }
    }
}
