package edu.cvmatch.analysis;

/** A row whose result JSON is not exactly {"score": 0..100}. Never caused by client input. */
class StoredResultInvalidException extends RuntimeException {
    StoredResultInvalidException(String message) {
        super(message);
    }
}
