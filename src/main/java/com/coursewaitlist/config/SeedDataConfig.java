package com.coursewaitlist.config;

import java.time.Clock;
import java.util.List;
import java.util.Set;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.coursewaitlist.domain.CourseOffering;
import com.coursewaitlist.domain.InMemoryLearnerDirectory;
import com.coursewaitlist.domain.InMemoryOfferingRepository;
import com.coursewaitlist.domain.Learner;
import com.coursewaitlist.domain.LearnerDirectory;
import com.coursewaitlist.domain.OfferingRepository;
import com.coursewaitlist.service.EnrollmentService;

/**
 * Wires the plain-Java domain and service, and seeds the in-memory data. Learner and offering
 * management are out of scope; state is lost on restart.
 *
 * <p>Seed: offering CS201, capacity 2, prerequisite CS101. L1–L4 and L6 have CS101; L5 has none.
 */
@Configuration
public class SeedDataConfig {

	public static final String OFFERING_ID = "CS201";

	@Bean
	Clock clock() {
		return Clock.systemUTC();
	}

	@Bean
	LearnerDirectory learnerDirectory() {
		Set<String> cs101 = Set.of("CS101");
		return new InMemoryLearnerDirectory(List.of(
				new Learner("L1", cs101),
				new Learner("L2", cs101),
				new Learner("L3", cs101),
				new Learner("L4", cs101),
				new Learner("L5", Set.of()),
				new Learner("L6", cs101)));
	}

	@Bean
	OfferingRepository offeringRepository() {
		return new InMemoryOfferingRepository(List.of(new CourseOffering(OFFERING_ID, 2, List.of("CS101"))));
	}

	@Bean
	EnrollmentService enrollmentService(OfferingRepository offerings, LearnerDirectory learners, Clock clock) {
		return new EnrollmentService(offerings, learners, clock);
	}
}
