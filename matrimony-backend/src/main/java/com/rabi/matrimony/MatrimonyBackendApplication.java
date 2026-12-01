package com.rabi.matrimony;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration;

@SpringBootApplication(exclude = UserDetailsServiceAutoConfiguration.class)
public class MatrimonyBackendApplication {

	public static void main(String[] args) {
		SpringApplication.run(MatrimonyBackendApplication.class, args);
	}

}
