package com.xinxi.ecom.promotion.calculation;

import com.xinxi.ecom.commons.security.CurrentUser;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Authoritative discount calculation; the security configuration requires a token.
 */
@RestController
@RequestMapping("/api/v1/promotions")
public class CalculationController {

    private final CalculationService calculationService;

    public CalculationController(CalculationService calculationService) {
        this.calculationService = calculationService;
    }

    @PostMapping("/calculate")
    public CalculationResult calculate(@Valid @RequestBody CalculationRequest request) {
        return calculationService.calculate(request, CurrentUser.requiredUserId());
    }
}
