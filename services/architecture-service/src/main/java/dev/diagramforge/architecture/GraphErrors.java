package dev.diagramforge.architecture;

import dev.diagramforge.platform.RequestContext;
import org.springframework.core.annotation.Order;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
@Order(-20)
class GraphErrors {
    static Invalid invalid(String code) {
        var issue = new ArchitectureIssue(ArchitectureIssue.Severity.ERROR, code, java.util.List.of());
        return new Invalid(new GraphValidator.Report(false, java.util.List.of(issue)));
    }

    static final class Invalid extends RuntimeException {
        private final GraphValidator.Report report;
        Invalid(GraphValidator.Report report) { this.report = report; }
    }

    @ExceptionHandler(Invalid.class)
    ProblemDetail invalid(Invalid failure) {
        var detail = ProblemDetail.forStatus(422);
        detail.setTitle("Invalid architecture graph");
        detail.setProperty("issues", failure.report.issues());
        detail.setProperty("correlationId", RequestContext.id());
        return detail;
    }
}
