package com.thewizecompany.billnova.config;


import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.ZoneId;
import java.util.List;

@Getter
@Setter
@Validated
@ConfigurationProperties(prefix = "app")
public class AppProperties {

    @Valid
    private final Security security = new Security();
    private String timezone = "UTC";
    @NotBlank(message = "Admin Email must be configured")
    private String resetEmail;
    @NotBlank(message = "Password Reset URL must be configured")
    private String passwordResetUrl;
    private final Company company = new Company();

    @Getter
    @Setter
    public static class Security {
        @Valid
        private final Jwt jwt = new Jwt();
        private final Cors cors = new Cors();
        private final RateLimit rateLimit = new RateLimit();
        private final Cookie cookie = new Cookie();

        @Getter
        @Setter
        public static class Jwt {

            @NotBlank(message = "Jwt access token secret must be configured")
            @Size(min = 32, message = "jwt access token secret must be at least 32 characters")
            private String accessTokenSecret;

            @NotBlank(message = "Jwt refresh token secret must be configured")
            @Size(min = 32, message = "jwt refresh token secret must be at least 32 characters")
            private String refreshTokenSecret;

            @Positive
            private long accessTokenExpiryMs = 900_000L; //15 minutes

            @Positive
            private long refreshTokenExpiryMs = 604_800_000L; // 7 days

        }

        @Getter
        @Setter
        public static class Cors {
            private String allowedOrigins;
            public List<String> getAllowedOrigins() {
                if(allowedOrigins == null || allowedOrigins.isBlank()) {
                    return List.of();
                }
                return java.util.Arrays.stream(allowedOrigins.split(","))
                        .map(String::trim)
                        .filter(o -> !o.isEmpty())
                        .toList();
            }
        }

        /**
         * Refresh-token cookie attributes.
         * "None" (forces Secure) is needed when the frontend and the API are on different SITES,
         * e.g. app.example.com -> billnova.onrender.com: a Lax/Strict cookie is neither stored nor
         * sent on cross-site XHR, so /auth/refresh would never receive it.
         * "Lax" is right (and safer) when both are served from the same site.
         */
        @Getter
        @Setter
        public static class Cookie {
            private String sameSite = "Lax";

            public boolean isSameSiteNone() {
                return "None".equalsIgnoreCase(sameSite);
            }
        }

        @Getter
        @Setter
        public static class RateLimit {
            private int requestsPerMinute = 60;
            private int maxLoginAttempts = 5;
        }


    }

    @Getter
    @Setter
    public static class Company {
        private String name = "The Wize Company";
        private String address = "";
        private String gst = "";
        private String email = "";
        private String phone = "";
    }

    public ZoneId getZoneId() {return ZoneId.of(this.timezone);}
}
