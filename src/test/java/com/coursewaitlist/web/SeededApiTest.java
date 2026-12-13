package com.coursewaitlist.web;

import static com.coursewaitlist.domain.InvariantAssertions.assertInvariants;
import static com.coursewaitlist.domain.InvariantAssertions.assertUnchanged;
import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import com.coursewaitlist.config.SeedDataConfig;
import com.coursewaitlist.domain.CourseOffering;
import com.coursewaitlist.domain.LearnerDirectory;
import com.coursewaitlist.domain.OfferingRepository;
import com.coursewaitlist.domain.OfferingSnapshot;

/**
 * Full context with the real seed data (CS201, capacity 2, prerequisite CS101; L5 lacks CS101).
 * Checks wiring and seed end to end, and asserts invariants on the real seeded offering. Each test
 * gets a fresh context, because tests mutate the in-memory state.
 */
@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class SeededApiTest {

	@Autowired
	private MockMvcTester mvc;

	@Autowired
	private OfferingRepository offerings;

	@Autowired
	private LearnerDirectory learners;

	private CourseOffering offering;

	@BeforeEach
	void setUp() {
		offering = offerings.findById(SeedDataConfig.OFFERING_ID).orElseThrow();
	}

	@Test
	void get_seededOffering_isEmptyWithCapacityTwo() {
		OfferingSnapshot before = offering.snapshot();

		assertThat(mvc.get().uri("/offerings/CS201"))
				.hasStatus(HttpStatus.OK)
				.bodyJson().isStrictlyEqualTo("""
						{"outcome":"OFFERING","offeringId":"CS201","capacity":2,"enrolled":[],"waitlist":[]}""");
		assertUnchanged(before, offering.snapshot());
		assertInvariants(before, offering.snapshot(), offering, learners);
	}

	@Test
	void get_blankOfferingId_returns400() {
		OfferingSnapshot before = offering.snapshot();

		assertThat(mvc.get().uri("/offerings/{id}", " "))
				.hasStatus(HttpStatus.BAD_REQUEST)
				.bodyJson().extractingPath("$.outcome").isEqualTo("INVALID_REQUEST");
		assertUnchanged(before, offering.snapshot());
		assertInvariants(before, offering.snapshot(), offering, learners);
	}

	@Test
	void enroll_seededLearnerWithoutCs101_returns422() {
		OfferingSnapshot before = offering.snapshot();

		assertThat(enroll("L5"))
				.hasStatus(HttpStatus.UNPROCESSABLE_CONTENT)
				.bodyJson().isStrictlyEqualTo("{\"outcome\":\"PREREQUISITE_NOT_MET\",\"missing\":[\"CS101\"]}");
		assertUnchanged(before, offering.snapshot());
		assertInvariants(before, offering.snapshot(), offering, learners);
	}

	@Test
	void drop_seatedLearnerWithWaitlist_promotesHeadOverHttp() {
		assertThat(enroll("L1")).hasStatus(HttpStatus.CREATED);
		assertThat(enroll("L2")).hasStatus(HttpStatus.CREATED);
		assertThat(enroll("L3")).hasStatus(HttpStatus.ACCEPTED);
		OfferingSnapshot before = offering.snapshot();

		assertThat(mvc.delete().uri("/offerings/CS201/enrollments/L1"))
				.hasStatus(HttpStatus.OK)
				.bodyJson().isStrictlyEqualTo("{\"outcome\":\"DROPPED\",\"promoted\":\"L3\",\"skipped\":[]}");
		assertThat(mvc.get().uri("/offerings/CS201"))
				.bodyJson().isStrictlyEqualTo("""
						{"outcome":"OFFERING","offeringId":"CS201","capacity":2,"enrolled":["L2","L3"],"waitlist":[]}""");
		assertInvariants(before, offering.snapshot(), offering, learners);
	}

	private MvcTestResult enroll(String learnerId) {
		return mvc.post().uri("/offerings/CS201/enrollments")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"learnerId\":\"" + learnerId + "\"}")
				.exchange();
	}
}
