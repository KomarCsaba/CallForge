package com.callforge.support;

import com.callforge.campaign.CampaignCommand;
import com.callforge.campaign.CampaignStatus;
import com.callforge.campaign.CampaignView;
import com.callforge.campaign.Campaigns;
import com.callforge.identity.UserAccounts;
import com.callforge.identity.UserSummary;
import com.callforge.lead.LeadCommands.CreateLead;
import com.callforge.lead.Leads;
import com.callforge.workspace.WorkspaceAccess;
import com.callforge.workspace.WorkspaceRole;
import com.callforge.workspace.Workspaces;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.Set;
import java.util.UUID;

/** Builds users, workspaces, leads and campaigns through the public module APIs. */
@Component
public class Fixtures {

    private final UserAccounts users;
    private final Workspaces workspaces;
    private final Leads leads;
    private final Campaigns campaigns;

    Fixtures(UserAccounts users, Workspaces workspaces, Leads leads, Campaigns campaigns) {
        this.users = users;
        this.workspaces = workspaces;
        this.leads = leads;
        this.campaigns = campaigns;
    }

    public WorkspaceAccess newWorkspace() {
        Workspaces.Signup signup = workspaces.signup(uniqueEmail(), "correct-horse-battery", "Owner", "Test Kft.", "hu");
        return workspaces.access(signup.workspace().id(), signup.user().id()).orElseThrow();
    }

    public WorkspaceAccess addMember(WorkspaceAccess owner, WorkspaceRole role) {
        UserSummary user = users.register(uniqueEmail(), "correct-horse-battery", role.name() + " user", "hu");
        workspaces.addMember(owner, user.email(), role);
        return workspaces.access(owner.workspaceId(), user.id()).orElseThrow();
    }

    public UUID lead(WorkspaceAccess access, String company, String phone) {
        return leads.create(access, new CreateLead(company, null, null, null, "Budapest", null, null, "Contact",
                null, null, phone, "test", null, BigDecimal.valueOf(100_000), null, null)).id();
    }

    public CampaignView activeCampaign(WorkspaceAccess access, int maxAttempts) {
        CampaignView c = campaigns.create(access, new CampaignCommand("Campaign " + UUID.randomUUID(), null, "Website",
                BigDecimal.valueOf(250_000), 1000, 100, null, maxAttempts, 2, Set.of()));
        return campaigns.changeStatus(access, c.id(), CampaignStatus.ACTIVE);
    }

    public static String uniqueEmail() {
        return "user-" + UUID.randomUUID() + "@example.com";
    }

    private static final java.util.concurrent.atomic.AtomicInteger PHONE_SEQ =
            new java.util.concurrent.atomic.AtomicInteger(1_000_000 + new java.util.Random().nextInt(7_000_000));

    /** A valid Hungarian mobile number, unique within the test run. */
    public static String nextPhone() {
        return "+3630" + PHONE_SEQ.getAndIncrement();
    }
}
