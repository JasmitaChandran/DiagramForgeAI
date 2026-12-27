package dev.diagramforge.architecture;

import org.springframework.boot.info.BuildProperties;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
final class StatusController {

    static final String PATH = "/api/v1/architecture/status";
    private final ServiceStatus status;

    StatusController(BuildProperties build) {
        status = new ServiceStatus(build.getArtifact(), build.getVersion());
    }

    @GetMapping(PATH)
    ServiceStatus status() {
        return status;
    }

    record ServiceStatus(String service, String version) {}
}
