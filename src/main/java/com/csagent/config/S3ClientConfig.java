package com.csagent.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;

@Configuration
public class S3ClientConfig {

    @Bean
    S3Client s3Client(org.springframework.core.env.Environment env) {
        String region = env.getProperty("spring.ai.bedrock.aws.region", "us-east-1");
        return S3Client.builder().region(Region.of(region)).build();
    }
}