package com.shopsphere.payment;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Deterministic in-process payment simulator. No network calls, no card data, no paid services.
 * The outcome is chosen by the client through {@link SimulatedOutcome} (default SUCCESS), so
 * both happy and failure paths can be exercised reproducibly from Postman, JMeter and tests.
 */
@Component
public class SimulatedPaymentGateway implements PaymentGateway {

    private static final Logger log = LoggerFactory.getLogger(SimulatedPaymentGateway.class);

    @Override
    public GatewayResult charge(ChargeRequest request) {
        if (request.outcome() == SimulatedOutcome.FAILURE) {
            log.info("[SIMULATED] Charge {} of {} via {} DECLINED", request.transactionId(), request.amount(), request.method());
            return GatewayResult.failure("Payment declined by issuer (simulated)");
        }
        log.info("[SIMULATED] Charge {} of {} via {} APPROVED", request.transactionId(), request.amount(), request.method());
        return GatewayResult.success();
    }

    @Override
    public GatewayResult refund(RefundRequest request) {
        log.info("[SIMULATED] Refund {} of {} ({})", request.transactionId(), request.amount(), request.reason());
        return GatewayResult.success();
    }
}
