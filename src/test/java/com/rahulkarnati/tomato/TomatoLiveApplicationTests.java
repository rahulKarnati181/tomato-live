package com.rahulkarnati.tomato;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = {
		"app.jwt.secret=test-only-secret-test-only-secret-1234", "app.webhook.secret=test-only"})
class TomatoLiveApplicationTests {

	@Test
	void contextLoads() {
	}

}
