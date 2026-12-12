package com.example.salesmgmt.controller;

import com.example.salesmgmt.domain.PaymentCycle;
import com.example.salesmgmt.domain.RouteCode;
import com.example.salesmgmt.service.VendorManagementService;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

@ControllerAdvice(assignableTypes = VendorHubController.class)
public class VendorManagementModelAdvice {

    private final VendorManagementService vendorManagementService;

    public VendorManagementModelAdvice(VendorManagementService vendorManagementService) {
        this.vendorManagementService = vendorManagementService;
    }

    @ModelAttribute("aiExportAllowed")
    public boolean aiExportAllowed() {
        var auth = org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getAuthorities().stream().anyMatch(role -> "ROLE_ADMIN".equals(role.getAuthority()));
    }

    @ModelAttribute("vendorProfiles")
    public Object vendorProfiles() {
        return vendorManagementService.findAllRows();
    }

    @ModelAttribute("routeCodes")
    public RouteCode[] routeCodes() {
        return RouteCode.values();
    }

    @ModelAttribute("paymentCycles")
    public PaymentCycle[] paymentCycles() {
        return PaymentCycle.values();
    }
}
