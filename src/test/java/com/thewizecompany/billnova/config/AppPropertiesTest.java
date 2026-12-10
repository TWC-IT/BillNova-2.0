package com.thewizecompany.billnova.config;

import com.thewizecompany.billnova.support.TestData;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;

import java.time.ZoneId;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class AppPropertiesTest {

    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    @Test
    void corsOriginsAreSplitTrimmedAndBlanksDropped() {
        AppProperties props = TestData.props();
        props.getSecurity().getCors().setAllowedOrigins(" http://a.com , http://b.com ,, ");
        assertThat(props.getSecurity().getCors().getAllowedOrigins())
                .containsExactly("http://a.com", "http://b.com");
    }

    @Test
    void corsOriginsEmptyWhenNotConfigured() {
        AppProperties props = TestData.props();
        props.getSecurity().getCors().setAllowedOrigins(null);
        assertThat(props.getSecurity().getCors().getAllowedOrigins()).isEmpty();
        props.getSecurity().getCors().setAllowedOrigins("   ");
        assertThat(props.getSecurity().getCors().getAllowedOrigins()).isEmpty();
    }

    @Test
    void defaultLoginAttemptLimitMatchesApplicationYaml() {
        assertThat(new AppProperties().getSecurity().getRateLimit().getMaxLoginAttempts()).isEqualTo(5);
    }

    @Test
    void companyDefaultsExist() {
        assertThat(new AppProperties().getCompany().getName()).isEqualTo("The Wize Company");
    }

    @Test
    void cookieDefaultsToLaxAndRecognisesNoneCaseInsensitively() {
        AppProperties.Security.Cookie cookie = new AppProperties().getSecurity().getCookie();
        assertThat(cookie.getSameSite()).isEqualTo("Lax");
        assertThat(cookie.isSameSiteNone()).isFalse();
        cookie.setSameSite("none");
        assertThat(cookie.isSameSiteNone()).isTrue();
    }

    @Test
    void zoneIdIsResolvable() {
        assertThat(TestData.props().getZoneId()).isInstanceOf(ZoneId.class);
    }

    @Test
    void validPropertiesPass() {
        assertThat(validator.validate(TestData.props())).isEmpty();
    }

    @Test
    void shortJwtSecretIsRejectedEvenThoughItIsNested() {
        // Regression: Security.jwt lacked @Valid, so nested constraints were never evaluated.
        AppProperties props = TestData.props();
        props.getSecurity().getJwt().setAccessTokenSecret("short");

        Set<ConstraintViolation<AppProperties>> violations = validator.validate(props);

        assertThat(violations).extracting(v -> v.getPropertyPath().toString())
                .anyMatch(path -> path.contains("accessTokenSecret"));
    }
}
