package com.coursewaitlist.domain;

import java.util.Objects;

/** Outcome of reading an offering's state. Same check order as enroll/drop: invalid -> not found. */
public sealed interface SnapshotResult {

	record Found(OfferingSnapshot snapshot) implements SnapshotResult {
		public Found {
			Objects.requireNonNull(snapshot, "snapshot");
		}
	}

	record InvalidRequest(String reason) implements SnapshotResult {
		public InvalidRequest {
			Objects.requireNonNull(reason, "reason");
		}
	}

	/** @param what always "offering" */
	record NotFound(String what) implements SnapshotResult {
		public NotFound {
			Objects.requireNonNull(what, "what");
		}
	}
}
