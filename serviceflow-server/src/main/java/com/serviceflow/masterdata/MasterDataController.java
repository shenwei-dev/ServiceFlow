package com.serviceflow.masterdata;

import com.serviceflow.shared.api.PageResponse;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class MasterDataController {

    private final MasterDataService masterDataService;

    public MasterDataController(MasterDataService masterDataService) {
        this.masterDataService = masterDataService;
    }

    @GetMapping("/customers")
    @PreAuthorize("hasAuthority('customer:read')")
    public PageResponse<MasterDataDtos.CustomerResponse> listCustomers(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String region,
            @RequestParam(required = false) String status) {
        return masterDataService.listCustomers(page, size, region, status);
    }

    @PostMapping("/customers")
    @PreAuthorize("hasAuthority('customer:write')")
    public MasterDataDtos.CustomerResponse createCustomer(
            @Valid @RequestBody MasterDataDtos.CustomerCreateRequest request) {
        return masterDataService.createCustomer(request);
    }

    @GetMapping("/customers/{id}")
    @PreAuthorize("hasAuthority('customer:read')")
    public MasterDataDtos.CustomerResponse getCustomer(@PathVariable Long id) {
        return masterDataService.getCustomer(id);
    }

    @PutMapping("/customers/{id}")
    @PreAuthorize("hasAuthority('customer:write')")
    public MasterDataDtos.CustomerResponse updateCustomer(
            @PathVariable Long id,
            @Valid @RequestBody MasterDataDtos.CustomerUpdateRequest request) {
        return masterDataService.updateCustomer(id, request);
    }

    @GetMapping("/customers/{id}/products")
    @PreAuthorize("hasAuthority('customer-product:read')")
    public PageResponse<MasterDataDtos.CustomerProductResponse> listCustomerProducts(
            @PathVariable Long id,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return masterDataService.listCustomerProducts(id, page, size);
    }

    @PostMapping("/customers/{id}/products")
    @PreAuthorize("hasAuthority('customer-product:write')")
    public MasterDataDtos.CustomerProductResponse createCustomerProduct(
            @PathVariable Long id,
            @Valid @RequestBody MasterDataDtos.CustomerProductCreateRequest request) {
        return masterDataService.createCustomerProduct(id, request);
    }

    @GetMapping("/product-models")
    @PreAuthorize("hasAuthority('product-model:read')")
    public PageResponse<MasterDataDtos.ProductModelResponse> listProductModels(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return masterDataService.listProductModels(page, size);
    }

    @PostMapping("/product-models")
    @PreAuthorize("hasAuthority('product-model:write')")
    public MasterDataDtos.ProductModelResponse createProductModel(
            @Valid @RequestBody MasterDataDtos.ProductModelCreateRequest request) {
        return masterDataService.createProductModel(request);
    }

    @GetMapping("/engineers")
    @PreAuthorize("hasAuthority('engineer:read')")
    public PageResponse<MasterDataDtos.EngineerResponse> listEngineers(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return masterDataService.listEngineers(page, size);
    }

    @GetMapping("/engineers/{id}")
    @PreAuthorize("hasAuthority('engineer:read')")
    public MasterDataDtos.EngineerResponse getEngineer(@PathVariable Long id) {
        return masterDataService.getEngineer(id);
    }

    @GetMapping("/engineers/{id}/skills")
    @PreAuthorize("hasAuthority('engineer:read')")
    public PageResponse<MasterDataDtos.EngineerSkillResponse> listEngineerSkills(
            @PathVariable Long id,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return masterDataService.listEngineerSkills(id, page, size);
    }

    @GetMapping("/spare-parts")
    @PreAuthorize("hasAuthority('spare-part:read')")
    public PageResponse<MasterDataDtos.SparePartResponse> listSpareParts(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return masterDataService.listSpareParts(page, size);
    }

    @PostMapping("/spare-parts")
    @PreAuthorize("hasAuthority('spare-part:write')")
    public MasterDataDtos.SparePartResponse createSparePart(
            @Valid @RequestBody MasterDataDtos.SparePartCreateRequest request) {
        return masterDataService.createSparePart(request);
    }

    @GetMapping("/spare-parts/{id}")
    @PreAuthorize("hasAuthority('spare-part:read')")
    public MasterDataDtos.SparePartResponse getSparePart(@PathVariable Long id) {
        return masterDataService.getSparePart(id);
    }

    @GetMapping("/spare-parts/{id}/compatibilities")
    @PreAuthorize("hasAuthority('spare-part:read')")
    public PageResponse<MasterDataDtos.PartCompatibilityResponse> listCompatibilities(
            @PathVariable Long id,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return masterDataService.listCompatibilities(id, page, size);
    }

    @GetMapping("/inventory")
    @PreAuthorize("hasAuthority('spare-part:read')")
    public PageResponse<MasterDataDtos.InventoryResponse> listInventory(
            @RequestParam Long sparePartId,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return masterDataService.listInventory(sparePartId, page, size);
    }
}
