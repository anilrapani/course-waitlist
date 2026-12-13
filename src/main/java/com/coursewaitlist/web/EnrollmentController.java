package com.coursewaitlist.web;

import java.util.Map;

import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.coursewaitlist.service.EnrollmentService;

/**
 * Thin HTTP adapter: parses the request, calls the service, maps the result. No business logic;
 * validation and every decision live in {@link EnrollmentService}.
 */
@RestController
@RequestMapping("/offerings/{offeringId}")
public class EnrollmentController {

	private final EnrollmentService service;

	public EnrollmentController(EnrollmentService service) {
		this.service = service;
	}

	/** Request body for enroll. A missing {@code learnerId} arrives as null; the service rejects it. */
	public record EnrollRequest(String learnerId) {
	}

	@PostMapping("/enrollments")
	public ResponseEntity<Map<String, Object>> enroll(@PathVariable String offeringId,
			@RequestBody EnrollRequest request) {
		return EnrollmentResponses.of(service.enroll(offeringId, request.learnerId()));
	}

	@DeleteMapping("/enrollments/{learnerId}")
	public ResponseEntity<Map<String, Object>> drop(@PathVariable String offeringId,
			@PathVariable String learnerId) {
		return EnrollmentResponses.of(service.drop(offeringId, learnerId));
	}

	@GetMapping
	public ResponseEntity<Map<String, Object>> get(@PathVariable String offeringId) {
		return service.snapshot(offeringId)
				.map(EnrollmentResponses::of)
				.orElseGet(() -> EnrollmentResponses.notFound("offering"));
	}

	/** Missing or malformed JSON body -> 400 INVALID_REQUEST, same shape as the service's rejection. */
	@ExceptionHandler(HttpMessageNotReadableException.class)
	public ResponseEntity<Map<String, Object>> unreadableBody(HttpMessageNotReadableException e) {
		return EnrollmentResponses.invalid("request body must be JSON like {\"learnerId\": \"...\"}");
	}
}
