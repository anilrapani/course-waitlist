package com.coursewaitlist.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * Full context with the real seed data (CS201, capacity 2, prerequisite CS101; L5 lacks CS101).
 * Checks wiring and seed end to end. Each test gets a fresh context, because tests mutate the
 * in-memory state.
 */
@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class SeededApiTest {

	@Autowired
	private MockMvcTester mvc;

	@Test
	void get_seededOffering_isEmptyWithCapacityTwo() {
		assertThat(mvc.get().uri("/offerings/CS201"))
				.hasStatus(HttpStatus.OK)
				.bodyJson().isStrictlyEqualTo("""
						{"outcome":"OFFERING","offeringId":"CS201","capacity":2,"enrolled":[],"waitlist":[]}""");
	}

	@Test
	void enroll_seededLearnerWithoutCs101_returns422() {
		assertThat(enroll("L5"))
				.hasStatus(HttpStatus.UNPROCESSABLE_CONTENT)
				.bodyJson().isStrictlyEqualTo("{\"outcome\":\"PREREQUISITE_NOT_MET\",\"missing\":[\"CS101\"]}");
	}

	@Test
	void drop_seatedLearnerWithWaitlist_promotesHeadOverHttp() {
		assertThat(enroll("L1")).hasStatus(HttpStatus.CREATED);
		assertThat(enroll("L2")).hasStatus(HttpStatus.CREATED);
		assertThat(enroll("L3")).hasStatus(HttpStatus.ACCEPTED);

		assertThat(mvc.delete().uri("/offerings/CS201/enrollments/L1"))
				.hasStatus(HttpStatus.OK)
				.bodyJson().isStrictlyEqualTo("{\"outcome\":\"DROPPED\",\"promoted\":\"L3\",\"skipped\":[]}");
		assertThat(mvc.get().uri("/offerings/CS201"))
				.bodyJson().isStrictlyEqualTo("""
						{"outcome":"OFFERING","offeringId":"CS201","capacity":2,"enrolled":["L2","L3"],"waitlist":[]}""");
	}

	private MvcTestResult enroll(String learnerId) {
		return mvc.post().uri("/offerings/CS201/enrollments")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"learnerId\":\"" + learnerId + "\"}")
				.exchange();
	}
}
