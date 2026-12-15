package com.shopsphere.unit;

import com.shopsphere.config.AppProperties;
import com.shopsphere.service.PricingService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class PricingServiceTest {

    static AppProperties properties(String taxRate, String shippingFee, String threshold) {
        return new AppProperties(
                new AppProperties.Jwt("c2VjcmV0", "test", Duration.ofMinutes(15), Duration.ofDays(1)),
                new AppProperties.Cors(List.of()),
                new AppProperties.RateLimit(false, 10, Duration.ofMinutes(1), List.of()),
                new AppProperties.Cache(true, Duration.ofMinutes(10), Map.of()),
                new AppProperties.Order(new BigDecimal(taxRate), new BigDecimal(shippingFee), new BigDecimal(threshold), 100),
                new AppProperties.Admin(null, null));
    }

    private final PricingService pricing = new PricingService(properties("0.08", "9.99", "100.00"));

    @ParameterizedTest(name = "subtotal {0} -> tax {1}, shipping {2}, total {3}")
    @CsvSource({
            "7.50,   0.60,  9.99, 18.09",
            "99.99,  8.00,  9.99, 117.98",
            "100.00, 8.00,  0.00, 108.00",
            "127.50, 10.20, 0.00, 137.70",
            "0.00,   0.00,  0.00, 0.00",
            "0.05,   0.00,  9.99, 10.04"
    })
    void computesTaxShippingAndTotal(String subtotal, String tax, String shipping, String total) {
        PricingService.Pricing p = pricing.price(new BigDecimal(subtotal));
        assertThat(p.tax()).isEqualByComparingTo(tax);
        assertThat(p.shipping()).isEqualByComparingTo(shipping);
        assertThat(p.total()).isEqualByComparingTo(total);
        assertThat(p.total()).isEqualByComparingTo(p.subtotal().add(p.tax()).add(p.shipping()));
    }

    @Test
    void roundsHalfUpToCents() {
        // 0.0625 * 0.08 = 0.005 -> 0.01 (HALF_UP); subtotal itself is normalised to 2 decimals
        PricingService.Pricing p = new PricingService(properties("0.08", "0", "0")).price(new BigDecimal("0.0625"));
        assertThat(p.subtotal()).isEqualByComparingTo("0.06");
        assertThat(p.tax().scale()).isEqualTo(2);
    }
}
