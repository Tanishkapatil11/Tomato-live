package com.tomatolive.support;

import com.tomatolive.common.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.UUID;

@RestController
public class SupportController {

    public record AskRequest(@NotNull UUID orderId, @NotBlank @Size(max = 500) String question) {
    }

    private final SupportService support;

    public SupportController(SupportService support) {
        this.support = support;
    }

    @PostMapping("/api/support/ask")
    public Map<String, Object> ask(@Valid @RequestBody AskRequest request) {
        return support.ask(CurrentUser.require(), request.orderId(), request.question());
    }
}
