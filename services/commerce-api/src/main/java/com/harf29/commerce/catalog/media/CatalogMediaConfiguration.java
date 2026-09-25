package com.harf29.commerce.catalog.media;

import java.net.URI;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;

@Configuration
@EnableConfigurationProperties(CatalogMediaProperties.class)
public class CatalogMediaConfiguration {
    @Bean(destroyMethod = "close")
    @ConditionalOnProperty(prefix = "catalog.media", name = "enabled", havingValue = "true")
    S3Client catalogS3Client(CatalogMediaProperties properties) {
        var builder = S3Client.builder()
            .region(Region.of(required(properties.getRegion(), "catalog.media.region")))
            .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create(
                required(properties.getAccessKey(), "catalog.media.access-key"),
                required(properties.getSecretKey(), "catalog.media.secret-key")
            )))
            .httpClientBuilder(UrlConnectionHttpClient.builder())
            .serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(true).build());

        if (properties.getEndpoint() != null && !properties.getEndpoint().isBlank()) {
            builder.endpointOverride(URI.create(properties.getEndpoint()));
        }
        return builder.build();
    }

    @Bean
    @ConditionalOnProperty(prefix = "catalog.media", name = "enabled", havingValue = "true")
    CatalogImageStorage catalogImageStorage(S3Client catalogS3Client, CatalogMediaProperties properties) {
        return new S3CatalogImageStorage(
            catalogS3Client,
            required(properties.getBucket(), "catalog.media.bucket"),
            new CatalogImageValidator(properties.getMaxBytes()),
            new CdnUrlPolicy(required(properties.getCdnBaseUrl(), "catalog.media.cdn-base-url"))
        );
    }

    private static String required(String value, String property) {
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(property + " must be configured when catalog media is enabled.");
        }
        return value;
    }
}
