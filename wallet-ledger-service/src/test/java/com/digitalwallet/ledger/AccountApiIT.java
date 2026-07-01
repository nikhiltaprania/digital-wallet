package com.digitalwallet.ledger;

import com.digitalwallet.ledger.support.AbstractPostgresIT;
import com.digitalwallet.ledger.support.TestSecurity;
import com.digitalwallet.ledger.web.dto.AccountResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Account API with real JWT auth: the owner comes from the token subject, ownership is
 * enforced (a user cannot read another's account), and an unauthenticated call is 401.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestSecurity.class)
class AccountApiIT extends AbstractPostgresIT {

    @Autowired
    private TestRestTemplate rest;

    @Test
    void createReadAndStatementForOwnAccount() {
        UUID owner = UUID.randomUUID();
        String token = TestSecurity.userToken(owner);

        ResponseEntity<AccountResponse> created = rest.exchange("/api/v1/accounts", HttpMethod.POST,
                new HttpEntity<>("{\"currency\":\"USD\"}", auth(token)), AccountResponse.class);
        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        AccountResponse body = created.getBody();
        assertThat(body.ownerId()).isEqualTo(owner);   // owner taken from the token, not the body
        assertThat(body.balance()).isZero();

        ResponseEntity<AccountResponse> fetched = rest.exchange("/api/v1/accounts/{id}", HttpMethod.GET,
                new HttpEntity<>(auth(token)), AccountResponse.class, body.accountId());
        assertThat(fetched.getStatusCode()).isEqualTo(HttpStatus.OK);

        ResponseEntity<String> statement = rest.exchange("/api/v1/accounts/{id}/statement", HttpMethod.GET,
                new HttpEntity<>(auth(token)), String.class, body.accountId());
        assertThat(statement.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(statement.getBody()).contains("\"totalElements\":0");
    }

    @Test
    void unauthenticatedRequestIsUnauthorized() {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        ResponseEntity<String> response = rest.exchange("/api/v1/accounts", HttpMethod.POST,
                new HttpEntity<>("{\"currency\":\"USD\"}", headers), String.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void cannotReadAnotherUsersAccount() {
        UUID alice = UUID.randomUUID();
        ResponseEntity<AccountResponse> created = rest.exchange("/api/v1/accounts", HttpMethod.POST,
                new HttpEntity<>("{\"currency\":\"USD\"}", auth(TestSecurity.userToken(alice))), AccountResponse.class);

        String bobToken = TestSecurity.userToken(UUID.randomUUID());
        ResponseEntity<String> bobView = rest.exchange("/api/v1/accounts/{id}", HttpMethod.GET,
                new HttpEntity<>(auth(bobToken)), String.class, created.getBody().accountId());
        assertThat(bobView.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void getUnknownAccountIsNotFound() {
        ResponseEntity<String> response = rest.exchange("/api/v1/accounts/{id}", HttpMethod.GET,
                new HttpEntity<>(auth(TestSecurity.userToken(UUID.randomUUID()))), String.class, UUID.randomUUID());
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    private static HttpHeaders auth(String token) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(token);
        return headers;
    }
}
