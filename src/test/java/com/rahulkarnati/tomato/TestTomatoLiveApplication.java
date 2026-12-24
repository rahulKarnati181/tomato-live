package com.rahulkarnati.tomato;

import org.springframework.boot.SpringApplication;

public class TestTomatoLiveApplication {

	public static void main(String[] args) {
		SpringApplication.from(TomatoLiveApplication::main).with(TestcontainersConfiguration.class).run(args);
	}

}
