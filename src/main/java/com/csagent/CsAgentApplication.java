package com.csagent;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

import com.csagent.config.DotEnvBootstrap;

@SpringBootApplication
public class CsAgentApplication {

    public static void main(String[] args) {
        DotEnvBootstrap.loadBeforeSpring();
        SpringApplication.run(CsAgentApplication.class, args);
    }
}