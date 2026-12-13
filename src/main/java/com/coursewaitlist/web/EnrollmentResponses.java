package com.coursewaitlist.web;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import com.coursewaitlist.domain.DropResult;
import com.coursewaitlist.domain.EnrollResult;
import com.coursewaitlist.domain.OfferingSnapshot;
import com.coursewaitlist.domain.SnapshotResult;

/**
 * Maps domain results to HTTP status + JSON body. Every body has an {@code "outcome"} discriminator
 * plus the result's fields. Status codes follow CLAUDE.md. The switches are exhaustive over the sealed
 * types, so a new result variant fails compilation here until it is mapped.
 */
final class EnrollmentResponses {

	private EnrollmentResponses() {
	}

	static ResponseEntity<Map<String, Object>> of(EnrollResult result) {
		return switch (result) {
			case EnrollResult.Enrolled r -> body(HttpStatus.CREATED, "ENROLLED");
			case EnrollResult.Waitlisted r -> body(HttpStatus.ACCEPTED, "WAITLISTED", "position", r.position());
			case EnrollResult.AlreadyEnrolled r -> body(HttpStatus.OK, "ALREADY_ENROLLED");
			case EnrollResult.AlreadyWaitlisted r ->
				body(HttpStatus.OK, "ALREADY_WAITLISTED", "position", r.position());
			case EnrollResult.PrerequisiteNotMet r ->
				body(HttpStatus.UNPROCESSABLE_CONTENT, "PREREQUISITE_NOT_MET", "missing", r.missing());
			case EnrollResult.InvalidRequest r -> invalid(r.reason());
			case EnrollResult.NotFound r -> notFound(r.what());
		};
	}

	static ResponseEntity<Map<String, Object>> of(DropResult result) {
		return switch (result) {
			case DropResult.Dropped r -> body(HttpStatus.OK, "DROPPED",
					"promoted", r.promoted().orElse(null), "skipped", r.skipped());
			case DropResult.LeftWaitlist r -> body(HttpStatus.OK, "LEFT_WAITLIST");
			case DropResult.NotEnrolled r -> body(HttpStatus.CONFLICT, "NOT_ENROLLED");
			case DropResult.InvalidRequest r -> invalid(r.reason());
			case DropResult.NotFound r -> notFound(r.what());
		};
	}

	static ResponseEntity<Map<String, Object>> of(SnapshotResult result) {
		return switch (result) {
			case SnapshotResult.Found(OfferingSnapshot s) -> body(HttpStatus.OK, "OFFERING",
					"offeringId", s.offeringId(), "capacity", s.capacity(),
					"enrolled", s.enrolled(), "waitlist", s.waitlist());
			case SnapshotResult.InvalidRequest r -> invalid(r.reason());
			case SnapshotResult.NotFound r -> notFound(r.what());
		};
	}

	static ResponseEntity<Map<String, Object>> invalid(String reason) {
		return body(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "reason", reason);
	}

	private static ResponseEntity<Map<String, Object>> notFound(String what) {
		return body(HttpStatus.NOT_FOUND, "NOT_FOUND", "what", what);
	}

	/** {@code fields} are key/value pairs. Values may be null (e.g. no learner promoted). */
	private static ResponseEntity<Map<String, Object>> body(HttpStatus status, String outcome, Object... fields) {
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("outcome", outcome);
		for (int i = 0; i < fields.length; i += 2) {
			body.put((String) fields[i], fields[i + 1]);
		}
		return ResponseEntity.status(status).body(body);
	}
}
