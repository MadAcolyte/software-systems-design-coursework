package com.dev.backend.gmail;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "gmail")
@Getter
@Setter
public class GmailProperties {
    private String clientId;
    private String clientSecret;
    private String redirectUri;
    private String tokenEncryptionKey;
}