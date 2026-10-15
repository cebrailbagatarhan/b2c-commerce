package com.harf29.commerce.storage;

import java.net.URI;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.model.ServerSideEncryption;

@Configuration
@EnableConfigurationProperties(PrivateDocumentProperties.class)
public class PrivateDocumentConfiguration {
    /** Own client and credentials: the private bucket is deliberately separate from the public media bucket. */
    @Bean(destroyMethod = "close")
    @ConditionalOnProperty(prefix = "private-documents.s3", name = "enabled", havingValue = "true")
    S3PrivateDocumentStore s3PrivateDocumentStore(PrivateDocumentProperties properties) {
        PrivateDocumentProperties.S3 c = properties.getS3();
        var builder = S3Client.builder()
            .region(Region.of(required(c.getRegion(), "private-documents.s3.region")))
            .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create(
                required(c.getAccessKey(), "private-documents.s3.access-key"),
                required(c.getSecretKey(), "private-documents.s3.secret-key"))))
            .httpClientBuilder(UrlConnectionHttpClient.builder())
            .serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(c.isPathStyle()).build());
        if (c.getEndpoint() != null && !c.getEndpoint().isBlank()) builder.endpointOverride(URI.create(c.getEndpoint()));
        return new S3PrivateDocumentStore(builder.build(), required(c.getBucket(), "private-documents.s3.bucket"),
            c.getPrefix(), sse(c.getSse()), c.getKmsKeyId());
    }

    @Bean
    PrivateDocumentStores privateDocumentStores(
        JdbcTemplate jdbc, PrivateDocumentProperties properties, ObjectProvider<S3PrivateDocumentStore> s3
    ) {
        return new PrivateDocumentStores(new DatabasePrivateDocumentStore(jdbc), s3.getIfAvailable(), properties.getBackend());
    }

    static ServerSideEncryption sse(String value) {
        String v = value == null ? "" : value.trim();
        if (v.equalsIgnoreCase("none")) return null;
        if (v.isEmpty() || v.equalsIgnoreCase("AES256")) return ServerSideEncryption.AES256;
        if (v.equalsIgnoreCase("aws:kms")) return ServerSideEncryption.AWS_KMS;
        throw new IllegalStateException("private-documents.s3.sse must be AES256, aws:kms or none.");
    }

    private static String required(String value, String property) {
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(property + " must be configured when the private document S3 store is enabled.");
        }
        return value;
    }
}
