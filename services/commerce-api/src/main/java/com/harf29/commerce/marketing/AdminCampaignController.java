package com.harf29.commerce.marketing;

import com.harf29.commerce.staff.StaffPrincipal;
import java.util.List;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/campaigns")
public class AdminCampaignController {
    private final AdminCampaignService campaigns;

    public AdminCampaignController(AdminCampaignService campaigns) {
        this.campaigns = campaigns;
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT','CONTENT')")
    public List<AdminCampaignService.CampaignRow> list() {
        return campaigns.list();
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT','CONTENT')")
    public AdminCampaignService.CampaignRow create(
        @AuthenticationPrincipal StaffPrincipal principal,
        @RequestBody AdminCampaignService.CampaignInput input
    ) {
        return campaigns.create(principal.staffId(), input);
    }

    @PutMapping("/{campaignId}")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT','CONTENT')")
    public AdminCampaignService.CampaignRow update(
        @AuthenticationPrincipal StaffPrincipal principal,
        @PathVariable long campaignId,
        @RequestBody AdminCampaignService.CampaignInput input
    ) {
        return campaigns.update(principal.staffId(), campaignId, input);
    }
}
