package dev.diagramforge.architecture;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@Profile("platform")
@RequestMapping("/api/v1/projects")
class Projects {
    private final JdbcClient db;

    Projects(JdbcClient db) { this.db = db; }

    record Create(@NotBlank @Size(max = 120) String name) {}

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    Project create(@AuthenticationPrincipal Jwt user, @Valid @RequestBody Create input) {
        var project = new Project(UUID.randomUUID(), input.name().strip(), 0);
        db.sql("insert into architecture.projects(id,owner_id,name) values(?,?,?)")
                .params(project.id(), UUID.fromString(user.getSubject()), project.name()).update();
        return project;
    }

    @GetMapping
    List<Project> list(@AuthenticationPrincipal Jwt user, @RequestParam(defaultValue = "0") int offset) {
        if (offset < 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        return db.sql("""
                select id,name,revision from architecture.projects where owner_id=? and deleted_at is null
                order by created_at desc,id limit 100 offset ?
                """).params(UUID.fromString(user.getSubject()), offset).query(Project.class).list();
    }

    @GetMapping("/{id}")
    Project project(@PathVariable UUID id, @AuthenticationPrincipal Jwt user) {
        return db.sql("""
                select id,name,revision from architecture.projects where id=? and owner_id=? and deleted_at is null
                """).params(id, UUID.fromString(user.getSubject())).query(Project.class).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    @PutMapping("/{id}")
    Project rename(@PathVariable UUID id, @AuthenticationPrincipal Jwt user, @RequestParam long revision,
                   @Valid @RequestBody Create input) {
        change(id, user, revision, input.name().strip());
        return new Project(id, input.name().strip(), revision + 1);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable UUID id, @AuthenticationPrincipal Jwt user, @RequestParam long revision) {
        change(id, user, revision, null);
    }

    private void change(UUID id, Jwt user, long revision, String name) {
        if (revision < 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        var owner = UUID.fromString(user.getSubject());
        int changed = name == null
                ? db.sql("""
                    update architecture.projects set deleted_at=now(),revision=revision+1
                    where id=? and owner_id=? and revision=? and deleted_at is null
                    """).params(id, owner, revision).update()
                : db.sql("""
                    update architecture.projects set name=?,revision=revision+1
                    where id=? and owner_id=? and revision=? and deleted_at is null
                    """).params(name, id, owner, revision).update();
        if (changed == 0) {
            project(id, user);
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
    }
}
