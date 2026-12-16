package com.arpit.schoolsync.service;

import com.arpit.schoolsync.api.ProblemException;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;

/** The expected failures of the service, each with a short machine-readable code. */
final class Failures {

    private Failures() {}

    static ProblemException datasetNotFound(String dataset) {
        return new ProblemException(HttpStatus.NOT_FOUND, "dataset_not_found",
                "No data has been received for dataset '" + printable(dataset) + "'.");
    }

    static ProblemException versionNotFound(String dataset, Object version) {
        return new ProblemException(HttpStatus.NOT_FOUND, "version_not_found",
                "Dataset '" + printable(dataset) + "' has no version " + version + ".");
    }

    static ProblemException notBuilt(String dataset, Object version) {
        String which = version == null ? "any version" : "version " + version;
        return new ProblemException(HttpStatus.CONFLICT, "not_built",
                "Dataset '" + printable(dataset) + "' has no completed build for " + which
                        + ". Start one with POST /datasets/" + printable(dataset) + "/builds.");
    }

    static ProblemException suggestionNotFound() {
        return new ProblemException(HttpStatus.NOT_FOUND, "suggestion_not_found", "No such suggestion.");
    }

    static ProblemException invalid(String code, List<String> problems) {
        return new ProblemException(HttpStatus.UNPROCESSABLE_ENTITY, code, String.join("; ", problems));
    }

    static ProblemException invalid(String code, String problem) {
        return new ProblemException(HttpStatus.UNPROCESSABLE_ENTITY, code, problem);
    }

    static ProblemException conflict(String code, String detail, Map<String, Object> extra) {
        return new ProblemException(HttpStatus.CONFLICT, code, detail, extra);
    }

    /** Client text is echoed back in messages only after trimming it to something short and printable. */
    private static String printable(String s) {
        String t = s == null ? "" : s.replaceAll("[^\\x20-\\x7E]", "?");
        return t.length() > 64 ? t.substring(0, 64) + "..." : t;
    }
}
