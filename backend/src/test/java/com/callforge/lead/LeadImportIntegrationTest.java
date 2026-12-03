package com.callforge.lead;

import com.callforge.calling.CallingEngine;
import com.callforge.campaign.CampaignView;
import com.callforge.support.Fixtures;
import com.callforge.support.IntegrationTest;
import com.callforge.workspace.WorkspaceAccess;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class LeadImportIntegrationTest extends IntegrationTest {

    @Autowired Fixtures fixtures;
    @Autowired LeadImporter importer;
    @Autowired CallingEngine engine;

    @Test
    void importsValidRowsSkipsDuplicatesAndQueuesIntoCampaign() throws Exception {
        WorkspaceAccess owner = fixtures.newWorkspace();
        CampaignView campaign = fixtures.activeCampaign(owner, 3);
        fixtures.lead(owner, "Existing Kft.", "+36 30 999 0001");
        TabularData data = TabularData.parseText("""
                Cégnév;Telefonszám;Város;Becsült érték
                Alfa Kft.;06 30 999 0002;Budapest;250 000 Ft
                Beta Bt.;+36 30 999 0001;Győr;
                ;06 30 999 0003;Pécs;
                Gamma Kft.;12;Szeged;
                Alfa másolat;+36309990002;Budapest;
                Delta Kft.;0036 1 234 0004;Debrecen;
                """);

        LeadImporter.Result result = importer.importRows(owner, data,
                LeadImporter.suggestMapping(data.headers()), new LeadImporter.Options("test.csv", campaign.id(), true));

        assertThat(result.totalRows()).isEqualTo(6);
        assertThat(result.created()).isEqualTo(2);
        assertThat(result.duplicates()).isEqualTo(2);
        assertThat(result.invalid()).isEqualTo(2);
        assertThat(result.errors()).extracting(LeadImporter.RowError::row).containsExactly(3, 4, 5, 6);
        assertThat(engine.queueStats(owner, campaign.id()).pending()).isEqualTo(2);
    }

    @Test
    void mappingRequiresCompanyName() {
        WorkspaceAccess owner = fixtures.newWorkspace();
        TabularData data = new TabularData(java.util.List.of("Phone"), java.util.List.of(java.util.List.of("+36301110000")));
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> importer.importRows(owner, data,
                Map.of(ImportField.PHONE, 0), new LeadImporter.Options(null, null, true)))
                .hasMessageContaining("company name");
    }
}
