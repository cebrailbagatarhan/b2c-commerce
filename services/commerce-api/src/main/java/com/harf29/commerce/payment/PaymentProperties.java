package com.harf29.commerce.payment;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "payment")
public class PaymentProperties {
    /** disabled (default) or fake. A real provider adapter is not implemented yet. */
    private String provider = "disabled";
    private final Fake fake = new Fake();

    public String getProvider() {
        return provider;
    }

    public void setProvider(String provider) {
        this.provider = provider;
    }

    public Fake getFake() {
        return fake;
    }

    public static class Fake {
        private String webhookSecret = "";
        private int maxSkewSeconds = 300;

        public String getWebhookSecret() {
            return webhookSecret;
        }

        public void setWebhookSecret(String webhookSecret) {
            this.webhookSecret = webhookSecret;
        }

        public int getMaxSkewSeconds() {
            return maxSkewSeconds;
        }

        public void setMaxSkewSeconds(int maxSkewSeconds) {
            this.maxSkewSeconds = maxSkewSeconds;
        }
    }
}
