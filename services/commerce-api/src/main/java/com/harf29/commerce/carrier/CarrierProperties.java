package com.harf29.commerce.carrier;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "carrier")
public class CarrierProperties {
    /** disabled (default) or fake. No real carrier adapter exists yet. */
    private String provider = "disabled";
    private boolean workerEnabled;
    private int batchSize = 10;
    private int maxAttempts = 8;
    private int leaseSeconds = 120;
    private int backoffBaseSeconds = 30;
    private int backoffMaxSeconds = 3600;
    private final Sender sender = new Sender();
    private final Fake fake = new Fake();

    public String getProvider() { return provider; }
    public void setProvider(String provider) { this.provider = provider; }
    public boolean isWorkerEnabled() { return workerEnabled; }
    public void setWorkerEnabled(boolean workerEnabled) { this.workerEnabled = workerEnabled; }
    public int getBatchSize() { return batchSize; }
    public void setBatchSize(int batchSize) { this.batchSize = batchSize; }
    public int getMaxAttempts() { return maxAttempts; }
    public void setMaxAttempts(int maxAttempts) { this.maxAttempts = maxAttempts; }
    public int getLeaseSeconds() { return leaseSeconds; }
    public void setLeaseSeconds(int leaseSeconds) { this.leaseSeconds = leaseSeconds; }
    public int getBackoffBaseSeconds() { return backoffBaseSeconds; }
    public void setBackoffBaseSeconds(int value) { this.backoffBaseSeconds = value; }
    public int getBackoffMaxSeconds() { return backoffMaxSeconds; }
    public void setBackoffMaxSeconds(int value) { this.backoffMaxSeconds = value; }
    public Sender getSender() { return sender; }
    public Fake getFake() { return fake; }

    /** Sender (company) profile sent on every shipment. No defaults: it must come from the environment. */
    public static class Sender {
        private String companyName = "";
        private String addressLine = "";
        private String district = "";
        private String city = "";
        private String postalCode = "";
        private String phone = "";

        public String getCompanyName() { return companyName; }
        public void setCompanyName(String value) { this.companyName = value; }
        public String getAddressLine() { return addressLine; }
        public void setAddressLine(String value) { this.addressLine = value; }
        public String getDistrict() { return district; }
        public void setDistrict(String value) { this.district = value; }
        public String getCity() { return city; }
        public void setCity(String value) { this.city = value; }
        public String getPostalCode() { return postalCode; }
        public void setPostalCode(String value) { this.postalCode = value; }
        public String getPhone() { return phone; }
        public void setPhone(String value) { this.phone = value; }

        public boolean complete() {
            return !blank(companyName) && !blank(addressLine) && !blank(city) && !blank(phone);
        }

        private static boolean blank(String value) { return value == null || value.isBlank(); }
    }

    public static class Fake {
        private String webhookSecret = "";
        private int maxSkewSeconds = 300;

        public String getWebhookSecret() { return webhookSecret; }
        public void setWebhookSecret(String value) { this.webhookSecret = value; }
        public int getMaxSkewSeconds() { return maxSkewSeconds; }
        public void setMaxSkewSeconds(int value) { this.maxSkewSeconds = value; }
    }
}
