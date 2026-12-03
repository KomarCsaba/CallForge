package com.callforge.telephony;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;

@Component
class TwilioSettings {

    final String accountSid;
    final String apiKeySid;
    final String apiKeySecret;
    final String authToken;
    final String twimlAppSid;
    final String callerId;
    final String publicBaseUrl;
    final Duration tokenTtl;

    TwilioSettings(@Value("${callforge.telephony.twilio.account-sid:}") String accountSid,
                   @Value("${callforge.telephony.twilio.api-key-sid:}") String apiKeySid,
                   @Value("${callforge.telephony.twilio.api-key-secret:}") String apiKeySecret,
                   @Value("${callforge.telephony.twilio.auth-token:}") String authToken,
                   @Value("${callforge.telephony.twilio.twiml-app-sid:}") String twimlAppSid,
                   @Value("${callforge.telephony.twilio.caller-id:}") String callerId,
                   @Value("${callforge.telephony.token-ttl:1h}") Duration tokenTtl,
                   @Value("${callforge.public-base-url}") String publicBaseUrl) {
        this.accountSid = accountSid;
        this.apiKeySid = apiKeySid;
        this.apiKeySecret = apiKeySecret;
        this.authToken = authToken;
        this.twimlAppSid = twimlAppSid;
        this.callerId = callerId;
        this.tokenTtl = tokenTtl;
        this.publicBaseUrl = publicBaseUrl.replaceAll("/$", "");
    }

    boolean enabled() {
        return !accountSid.isBlank() && !apiKeySid.isBlank() && !apiKeySecret.isBlank() && !authToken.isBlank()
                && !twimlAppSid.isBlank() && !callerId.isBlank();
    }

    String webhookUrl(String path) {
        return publicBaseUrl + "/api/v1/public/webhooks/twilio/" + path;
    }
}
