package edu.cvmatch.health;

public interface DatabaseHealth {

    /** True if the database answered a trivial query within about a second. */
    boolean isReady();
}
