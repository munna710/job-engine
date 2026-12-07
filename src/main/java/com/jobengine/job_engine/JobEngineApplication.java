package com.jobengine.job_engine;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class JobEngineApplication {

	public static void main(String[] args) {
		SpringApplication.run(JobEngineApplication.class, args);
	}

}
