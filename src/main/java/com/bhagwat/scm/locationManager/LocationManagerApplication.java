package com.bhagwat.scm.locationManager;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import com.bhagwat.scm.observability.annotation.EnableObservability;

@SpringBootApplication
@EnableObservability
public class LocationManagerApplication {

	public static void main(String[] args) {
		SpringApplication.run(LocationManagerApplication.class, args);
	}

}
