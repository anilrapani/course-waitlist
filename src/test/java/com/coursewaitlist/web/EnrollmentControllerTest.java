package com.coursewaitlist.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import com.coursewaitlist.domain.DropResult;
import com.coursewaitlist.domain.EnrollResult;
import com.coursewaitlist.domain.OfferingSnapshot;
import com.coursewaitlist.domain.SnapshotResult;
import com.coursewaitlist.service.EnrollmentService;

/**
 * Web slice only: the service is mocked, so each test pins one result -> status + body mapping
 * (CLAUDE.md). Business behaviour is covered by the service tests. Invariant assertions don't apply
 * here because no offering state exists in this slice.
 */
@WebMvcTest(EnrollmentController.class)
class EnrollmentControllerTest {

	@Autowired
	private MockMvcTester mvc;

	@MockitoBean
	private EnrollmentService service;

	// ---- POST /offerings/{offeringId}/enrollments ----

	@Test
	void enroll_enrolled_returns201() {
		when(service.enroll("CS201", "L1")).thenReturn(new EnrollResult.Enrolled());

		assertThat(enroll("CS201", "{\"learnerId\":\"L1\"}"))
				.hasStatus(HttpStatus.CREATED)
				.bodyJson().isStrictlyEqualTo("{\"outcome\":\"ENROLLED\"}");
		verify(service).enroll("CS201", "L1");
	}

	@Test
	void enroll_waitlisted_returns202WithPosition() {
		when(service.enroll("CS201", "L3")).thenReturn(new EnrollResult.Waitlisted(1));

		assertThat(enroll("CS201", "{\"learnerId\":\"L3\"}"))
				.hasStatus(HttpStatus.ACCEPTED)
				.bodyJson().isStrictlyEqualTo("{\"outcome\":\"WAITLISTED\",\"position\":1}");
	}

	@Test
	void enroll_alreadyEnrolled_returns200() {
		when(service.enroll("CS201", "L1")).thenReturn(new EnrollResult.AlreadyEnrolled());

		assertThat(enroll("CS201", "{\"learnerId\":\"L1\"}"))
				.hasStatus(HttpStatus.OK)
				.bodyJson().isStrictlyEqualTo("{\"outcome\":\"ALREADY_ENROLLED\"}");
	}

	@Test
	void enroll_alreadyWaitlisted_returns200WithPosition() {
		when(service.enroll("CS201", "L3")).thenReturn(new EnrollResult.AlreadyWaitlisted(2));

		assertThat(enroll("CS201", "{\"learnerId\":\"L3\"}"))
				.hasStatus(HttpStatus.OK)
				.bodyJson().isStrictlyEqualTo("{\"outcome\":\"ALREADY_WAITLISTED\",\"position\":2}");
	}

	@Test
	void enroll_prerequisiteNotMet_returns422WithMissing() {
		when(service.enroll("CS201", "L5")).thenReturn(new EnrollResult.PrerequisiteNotMet(List.of("CS101")));

		assertThat(enroll("CS201", "{\"learnerId\":\"L5\"}"))
				.hasStatus(HttpStatus.UNPROCESSABLE_CONTENT)
				.bodyJson().isStrictlyEqualTo("{\"outcome\":\"PREREQUISITE_NOT_MET\",\"missing\":[\"CS101\"]}");
	}

	@Test
	void enroll_invalidRequest_returns400WithReason() {
		when(service.enroll("CS201", null)).thenReturn(new EnrollResult.InvalidRequest("learnerId must not be blank"));

		assertThat(enroll("CS201", "{}"))
				.hasStatus(HttpStatus.BAD_REQUEST)
				.bodyJson().isStrictlyEqualTo(
						"{\"outcome\":\"INVALID_REQUEST\",\"reason\":\"learnerId must not be blank\"}");
	}

	@Test
	void enroll_malformedJson_returns400WithoutCallingService() {
		assertThat(enroll("CS201", "{not json"))
				.hasStatus(HttpStatus.BAD_REQUEST)
				.bodyJson().extractingPath("$.outcome").isEqualTo("INVALID_REQUEST");
		verifyNoInteractions(service);
	}

	@Test
	void enroll_missingBody_returns400WithoutCallingService() {
		assertThat(mvc.post().uri("/offerings/CS201/enrollments").contentType(MediaType.APPLICATION_JSON))
				.hasStatus(HttpStatus.BAD_REQUEST)
				.bodyJson().extractingPath("$.outcome").isEqualTo("INVALID_REQUEST");
		verifyNoInteractions(service);
	}

	@Test
	void enroll_notFound_returns404WithWhat() {
		when(service.enroll("NOPE", "L1")).thenReturn(new EnrollResult.NotFound("offering"));

		assertThat(enroll("NOPE", "{\"learnerId\":\"L1\"}"))
				.hasStatus(HttpStatus.NOT_FOUND)
				.bodyJson().isStrictlyEqualTo("{\"outcome\":\"NOT_FOUND\",\"what\":\"offering\"}");
	}

	// ---- DELETE /offerings/{offeringId}/enrollments/{learnerId} ----

	@Test
	void drop_droppedWithPromotion_returns200WithPromotedAndSkipped() {
		when(service.drop("CS201", "L1"))
				.thenReturn(new DropResult.Dropped(Optional.of("L4"), List.of("L3")));

		assertThat(drop("CS201", "L1"))
				.hasStatus(HttpStatus.OK)
				.bodyJson().isStrictlyEqualTo(
						"{\"outcome\":\"DROPPED\",\"promoted\":\"L4\",\"skipped\":[\"L3\"]}");
		verify(service).drop("CS201", "L1");
	}

	@Test
	void drop_droppedWithoutPromotion_returns200WithNullPromoted() {
		when(service.drop("CS201", "L1")).thenReturn(new DropResult.Dropped(Optional.empty(), List.of()));

		assertThat(drop("CS201", "L1"))
				.hasStatus(HttpStatus.OK)
				.bodyJson().isStrictlyEqualTo("{\"outcome\":\"DROPPED\",\"promoted\":null,\"skipped\":[]}");
	}

	@Test
	void drop_leftWaitlist_returns200() {
		when(service.drop("CS201", "L3")).thenReturn(new DropResult.LeftWaitlist());

		assertThat(drop("CS201", "L3"))
				.hasStatus(HttpStatus.OK)
				.bodyJson().isStrictlyEqualTo("{\"outcome\":\"LEFT_WAITLIST\"}");
	}

	@Test
	void drop_notEnrolled_returns409() {
		when(service.drop("CS201", "L6")).thenReturn(new DropResult.NotEnrolled());

		assertThat(drop("CS201", "L6"))
				.hasStatus(HttpStatus.CONFLICT)
				.bodyJson().isStrictlyEqualTo("{\"outcome\":\"NOT_ENROLLED\"}");
	}

	@Test
	void drop_invalidRequest_returns400WithReason() {
		when(service.drop("CS201", " ")).thenReturn(new DropResult.InvalidRequest("learnerId must not be blank"));

		assertThat(drop("CS201", " "))
				.hasStatus(HttpStatus.BAD_REQUEST)
				.bodyJson().isStrictlyEqualTo(
						"{\"outcome\":\"INVALID_REQUEST\",\"reason\":\"learnerId must not be blank\"}");
	}

	@Test
	void drop_notFound_returns404WithWhat() {
		when(service.drop("CS201", "nobody")).thenReturn(new DropResult.NotFound("learner"));

		assertThat(drop("CS201", "nobody"))
				.hasStatus(HttpStatus.NOT_FOUND)
				.bodyJson().isStrictlyEqualTo("{\"outcome\":\"NOT_FOUND\",\"what\":\"learner\"}");
	}

	// ---- GET /offerings/{offeringId} ----

	@Test
	void get_knownOffering_returns200WithSnapshot() {
		when(service.snapshot("CS201")).thenReturn(new SnapshotResult.Found(
				new OfferingSnapshot("CS201", 2, List.of("L1", "L2"), List.of("L3"))));

		assertThat(mvc.get().uri("/offerings/{id}", "CS201"))
				.hasStatus(HttpStatus.OK)
				.bodyJson().isStrictlyEqualTo("""
						{"outcome":"OFFERING","offeringId":"CS201","capacity":2,
						 "enrolled":["L1","L2"],"waitlist":["L3"]}""");
	}

	@Test
	void get_unknownOffering_returns404() {
		when(service.snapshot("NOPE")).thenReturn(new SnapshotResult.NotFound("offering"));

		assertThat(mvc.get().uri("/offerings/{id}", "NOPE"))
				.hasStatus(HttpStatus.NOT_FOUND)
				.bodyJson().isStrictlyEqualTo("{\"outcome\":\"NOT_FOUND\",\"what\":\"offering\"}");
	}

	@Test
	void get_invalidRequest_returns400WithReason() {
		when(service.snapshot(" ")).thenReturn(new SnapshotResult.InvalidRequest("offeringId must not be blank"));

		assertThat(mvc.get().uri("/offerings/{id}", " "))
				.hasStatus(HttpStatus.BAD_REQUEST)
				.bodyJson().isStrictlyEqualTo(
						"{\"outcome\":\"INVALID_REQUEST\",\"reason\":\"offeringId must not be blank\"}");
	}

	// ---- helpers ----

	private MvcTestResult enroll(String offeringId, String json) {
		return mvc.post().uri("/offerings/{id}/enrollments", offeringId)
				.contentType(MediaType.APPLICATION_JSON)
				.content(json)
				.exchange();
	}

	private MvcTestResult drop(String offeringId, String learnerId) {
		return mvc.delete().uri("/offerings/{id}/enrollments/{learnerId}", offeringId, learnerId).exchange();
	}
}
