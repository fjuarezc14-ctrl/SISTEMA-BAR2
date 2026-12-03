package com.percy.cursos;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class JaranaBarApplication {

	public static void main(String[] args) {
		SpringApplication.run(JaranaBarApplication.class, args);
	}

}