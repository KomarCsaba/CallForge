package com.callforge.telephony;

import com.callforge.telephony.CloudCalling.CloudStatus;
import com.callforge.telephony.CloudCalling.VoiceToken;
import com.callforge.workspace.WorkspaceAccess;
import io.swagger.v3.oas.annotations.Hidden;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

@RestController
@RequestMapping("/api/v1")
class TelephonyController {

    private static final Logger log = LoggerFactory.getLogger(TelephonyController.class);

    private final CloudCalling cloud;
    private final TwilioSettings settings;

    TelephonyController(CloudCalling cloud, TwilioSettings settings) {
        this.cloud = cloud;
        this.settings = settings;
    }

    @GetMapping("/calling/cloud")
    CloudStatus status(WorkspaceAccess access) {
        return cloud.status(access);
    }

    @PostMapping("/calling/cloud/token")
    VoiceToken token(WorkspaceAccess access) {
        return cloud.token(access);
    }

    @Hidden
    @PostMapping(value = "/public/webhooks/twilio/voice", produces = MediaType.APPLICATION_XML_VALUE)
    ResponseEntity<String> voice(HttpServletRequest request) {
        Map<String, String> params = bodyParams(request);
        if (!verified(request, "voice", params)) return ResponseEntity.status(403).build();
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_XML)
                .body(cloud.voiceTwiml(params.get("CallId"), params.get("From"), params.get("CallSid")));
    }

    @Hidden
    @PostMapping("/public/webhooks/twilio/status")
    ResponseEntity<Void> status(HttpServletRequest request) {
        Map<String, String> params = bodyParams(request);
        if (!verified(request, "status", params)) return ResponseEntity.status(403).build();
        cloud.statusCallback(request.getParameter("callId"), params.get("CallStatus"), params.get("CallDuration"));
        return ResponseEntity.noContent().build();
    }

    /** POST form parameters only: the servlet parameter map also holds the query string, which Twilio signs as part of the URL. */
    private static Map<String, String> bodyParams(HttpServletRequest request) {
        Set<String> queryKeys = request.getQueryString() == null ? Set.of()
                : UriComponentsBuilder.newInstance().query(request.getQueryString()).build().getQueryParams().keySet();
        Map<String, String> params = new HashMap<>();
        request.getParameterMap().forEach((k, v) -> {
            if (!queryKeys.contains(k) && v.length > 0) params.put(k, v[0]);
        });
        return params;
    }

    private boolean verified(HttpServletRequest request, String path, Map<String, String> params) {
        if (!settings.enabled()) return false;
        // Twilio signs the URL it called: the configured public address, not the one behind the proxy.
        String url = settings.webhookUrl(path) + (request.getQueryString() == null ? "" : "?" + request.getQueryString());
        boolean ok = TwilioCrypto.validSignature(settings.authToken, url, params, request.getHeader("X-Twilio-Signature"));
        if (!ok) log.warn("Rejected a Twilio webhook with an invalid signature ({})", path);
        return ok;
    }
}
