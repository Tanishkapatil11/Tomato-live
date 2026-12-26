package com.tomatolive.payment;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
public class PaymentController {

    private final PaymentService payments;

    public PaymentController(PaymentService payments) {
        this.payments = payments;
    }

    /** The raw bytes are what was signed, so the body is not parsed before verification. */
    @PostMapping("/api/payments/webhook")
    public Map<String, Object> webhook(@RequestHeader(value = "X-Signature", required = false) String signature,
                                       @RequestBody byte[] body) {
        payments.receive(signature, body);
        return Map.of("received", true);
    }
}
