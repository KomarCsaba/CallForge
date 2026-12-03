package com.callforge.calling;

import com.callforge.lead.LeadsImported;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** Puts freshly imported leads into the campaign queue chosen in the import wizard. */
@Component
class ImportListener {

    private final CallingEngine engine;

    ImportListener(CallingEngine engine) {
        this.engine = engine;
    }

    @EventListener
    void on(LeadsImported event) {
        if (event.campaignId() != null) {
            engine.enqueueTrusted(event.workspaceId(), event.campaignId(), event.leadIds());
        }
    }
}
