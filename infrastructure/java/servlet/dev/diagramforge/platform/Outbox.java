package dev.diagramforge.platform;

import java.time.Instant;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

@Component
@Profile("platform")
public class Outbox {
    private final JdbcClient db;
    private final ObjectMapper json;

    public Outbox(JdbcClient db, ObjectMapper json) {
        this.db = db;
        this.json = json;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void append(Event.Type type, UUID projectId, String correlation, Object payload) {
        var event = new Event(UUID.randomUUID(), type, 1, correlation, projectId,
                Instant.now(), json.valueToTree(payload));
        db.sql("insert into event_outbox(event_id,body) values (?,cast(? as jsonb))")
                .params(event.eventId(), json.writeValueAsString(event)).update();
    }
}
