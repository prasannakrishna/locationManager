package com.bhagwat.scm.locationManager.service;

import java.util.Optional;

/** Which cluster a pin code is in. Empty when no cluster has that pin code (nothing is guessed from the first digits alone). */
public interface ClusterLocator {
    Optional<String> clusterOf(String pincode);
}
