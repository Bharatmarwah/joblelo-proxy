package com.bharat.joblelo_proxy;

import com.bharat.joblelo_proxy.loadbalancer.BackendLoadBalancerConfiguration;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.loadbalancer.annotation.LoadBalancerClients;

@SpringBootApplication
@LoadBalancerClients(defaultConfiguration = BackendLoadBalancerConfiguration.class)
public class JobleloProxyApplication {

	public static void main(String[] args) {
		SpringApplication.run(JobleloProxyApplication.class, args);
	}

}
