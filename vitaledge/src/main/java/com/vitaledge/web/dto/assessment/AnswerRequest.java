package com.vitaledge.web.dto.assessment;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import java.util.UUID;

public record AnswerRequest(
        @NotNull UUID questionId,
        @NotNull Object value
) {
    public record Batch(
            // D-42: an empty batch previously fell through to the D-05 NO_ANSWERS-style
            // paths with a confusing error; bean validation now rejects it up front.
            @NotEmpty List<AnswerRequest> answers
    ) {
    }
}