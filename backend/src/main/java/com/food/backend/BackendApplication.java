package com.food.backend;

import com.food.backend.service.admin.AdminBootstrapRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.SpringBootApplication;

import java.util.Map;

@SpringBootApplication
public class BackendApplication {

	public static void main(String[] args) {
		SpringApplication app = new SpringApplication(BackendApplication.class);
		// ตั้งแอดมินคนแรก (--app.admin.grant=<username>): ไม่เปิดเว็บเซิร์ฟเวอร์ / ไม่โหลดโมเดล LLM — ทำเสร็จแล้วปิดเอง
		if (AdminBootstrapRunner.requested(args)) {
			app.setWebApplicationType(WebApplicationType.NONE);
			app.setDefaultProperties(Map.of("app.llm.warmup-on-startup", "false"));
		}
		app.run(args);
	}

}
