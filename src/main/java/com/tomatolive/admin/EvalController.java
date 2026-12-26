package com.tomatolive.admin;

import com.tomatolive.common.ApiException;
import com.tomatolive.config.AppProperties;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
public class EvalController {

    private final EvalService eval;
    private final AppProperties properties;

    public EvalController(EvalService eval, AppProperties properties) {
        this.eval = eval;
        this.properties = properties;
    }

    @PostMapping("/api/eval/actors")
    public Map<String, Object> actors(@Valid @RequestBody EvalService.ActorRequest request) {
        if (!properties.evalMode()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "Not found");
        }
        return eval.create(request);
    }
}
