package dev.fknemi.stmswarm.stm_swarm.agent;

import jakarta.annotation.PostConstruct;

import dev.fknemi.stmswarm.stm_swarm.workspace.InMemoryStore;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "stmswarm.workspace.mode", havingValue = "memory", matchIfMissing = true)
public class MockCodebase {

	public static final String POM = "pom.xml";

	public static final String APPLICATION = "src/main/java/com/acme/shop/ShopApplication.java";

	public static final String ORDER_CONTROLLER = "src/main/java/com/acme/shop/web/OrderController.java";

	public static final String ORDER_SERVICE = "src/main/java/com/acme/shop/service/OrderService.java";

	public static final String ORDER_REPOSITORY = "src/main/java/com/acme/shop/repository/OrderRepository.java";

	public static final String ORDER = "src/main/java/com/acme/shop/model/Order.java";

	public static final String AUTH_SERVICE = "src/main/java/com/acme/shop/service/AuthService.java";

	public static final String USER_REPOSITORY = "src/main/java/com/acme/shop/repository/UserRepository.java";

	public static final String BILLING_INVOICE = "src/main/java/com/acme/shop/billing/Invoice.java";

	public static final String PROPERTIES = "src/main/resources/application.properties";

	public static final String ORDER_SERVICE_TEST = "src/test/java/com/acme/shop/service/OrderServiceTest.java";

	public static final String DEMO_MAIN = APPLICATION;

	private final InMemoryStore store;

	public MockCodebase(InMemoryStore store) {
		this.store = store;
	}

	@PostConstruct
	public void seed() {
		store.create(POM, """
				<project xmlns="http://maven.apache.org/POM/4.0.0">
				    <modelVersion>4.0.0</modelVersion>
				    <parent>
				        <groupId>org.springframework.boot</groupId>
				        <artifactId>spring-boot-starter-parent</artifactId>
				        <version>3.5.16</version>
				    </parent>
				    <groupId>com.acme</groupId>
				    <artifactId>shop</artifactId>
				    <version>1.4.0</version>
				    <properties>
				        <java.version>21</java.version>
				    </properties>
				    <dependencies>
				        <dependency>
				            <groupId>org.springframework.boot</groupId>
				            <artifactId>spring-boot-starter-web</artifactId>
				        </dependency>
				        <dependency>
				            <groupId>org.springframework.boot</groupId>
				            <artifactId>spring-boot-starter-test</artifactId>
				            <scope>test</scope>
				        </dependency>
				    </dependencies>
				</project>
				""");
		store.create(APPLICATION, """
				package com.acme.shop;

				import org.springframework.boot.SpringApplication;
				import org.springframework.boot.autoconfigure.SpringBootApplication;

				@SpringBootApplication
				public class ShopApplication {

					public static void main(String[] args) {
						SpringApplication.run(ShopApplication.class, args);
					}

				}
				""");
		store.create(AUTH_SERVICE, """
				package com.acme.shop.service;

				import org.springframework.stereotype.Service;

				@Service
				public class AuthService {

					public boolean validateToken(String token) {
						return token != null && !token.isBlank();
					}

					public String issueToken(String customerEmail) {
						return "tok_" + Integer.toHexString(customerEmail.hashCode());
					}

				}
				""");
		store.create(ORDER, """
				package com.acme.shop.model;

				public class Order {

					private final String id;

					private final String customerEmail;

					private final long totalCents;

					private String status;

					public Order(String id, String customerEmail, long totalCents) {
						this.id = id;
						this.customerEmail = customerEmail;
						this.totalCents = totalCents;
						this.status = "NEW";
					}

					public String getId() {
						return id;
					}

					public String getCustomerEmail() {
						return customerEmail;
					}

					public long getTotalCents() {
						return totalCents;
					}

					public String getStatus() {
						return status;
					}

					public void setStatus(String status) {
						this.status = status;
					}

				}
				""");
		store.create(ORDER_REPOSITORY, """
				package com.acme.shop.repository;

				import java.util.Optional;

				import com.acme.shop.model.Order;
				import org.springframework.stereotype.Repository;

				@Repository
				public class OrderRepository {

					public Optional<Order> findById(String id) {
						return Optional.empty();
					}

					public Order save(Order order) {
						return order;
					}

				}
				""");
		store.create(ORDER_SERVICE, """
				package com.acme.shop.service;

				import com.acme.shop.model.Order;
				import com.acme.shop.repository.OrderRepository;
				import org.springframework.stereotype.Service;

				@Service
				public class OrderService {

					private final OrderRepository repository;

					public OrderService(OrderRepository repository) {
						this.repository = repository;
					}

					public Order create(String customerEmail, long totalCents) {
						Order order = new Order("ord_" + System.nanoTime(), customerEmail, totalCents);
						return repository.save(order);
					}

					public Order find(String id) {
						return repository.findById(id).orElseThrow(() -> new IllegalArgumentException("unknown order"));
					}

				}
				""");
		store.create(ORDER_CONTROLLER, """
				package com.acme.shop.web;

				import com.acme.shop.model.Order;
				import com.acme.shop.service.OrderService;
				import org.springframework.web.bind.annotation.GetMapping;
				import org.springframework.web.bind.annotation.PathVariable;
				import org.springframework.web.bind.annotation.PostMapping;
				import org.springframework.web.bind.annotation.RequestParam;
				import org.springframework.web.bind.annotation.RestController;

				@RestController
				public class OrderController {

					private final OrderService orderService;

					public OrderController(OrderService orderService) {
						this.orderService = orderService;
					}

					@PostMapping("/orders")
					public Order create(@RequestParam String customerEmail, @RequestParam long totalCents) {
						return orderService.create(customerEmail, totalCents);
					}

					@GetMapping("/orders/{id}")
					public Order get(@PathVariable String id) {
						return orderService.find(id);
					}

				}
				""");
		store.create(USER_REPOSITORY, """
				package com.acme.shop.repository;

				import java.util.Optional;

				import org.springframework.stereotype.Repository;

				@Repository
				public class UserRepository {

					public Optional<String> findByEmail(String email) {
						return Optional.ofNullable(email).filter(value -> value.contains("@"));
					}

				}
				""");
		store.create(BILLING_INVOICE, """
				package com.acme.shop.billing;

				import com.acme.shop.model.Order;
				import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

				@Component
				public class Invoice {

					public long totalCents(Order order) {
						return order.getTotalCents();
					}

					public String describe(Order order) {
						return "invoice for " + order.getCustomerEmail() + ": " + totalCents(order) + " cents";
					}

				}
				""");
		store.create(PROPERTIES, """
				spring.application.name=shop
				server.port=8080

				logging.level.com.acme.shop=INFO
				""");
		store.create(ORDER_SERVICE_TEST, """
				package com.acme.shop.service;

				import com.acme.shop.repository.OrderRepository;
				import org.junit.jupiter.api.Test;

				import static org.assertj.core.api.Assertions.assertThat;

				class OrderServiceTest {

					private final OrderService service = new OrderService(new OrderRepository());

					@Test
					void createsAnOrderForTheCustomer() {
						var order = service.create("buyer@acme.test", 1999);

						assertThat(order.getCustomerEmail()).isEqualTo("buyer@acme.test");
						assertThat(order.getTotalCents()).isEqualTo(1999);
						assertThat(order.getStatus()).isEqualTo("NEW");
					}

				}
				""");
	}

}
