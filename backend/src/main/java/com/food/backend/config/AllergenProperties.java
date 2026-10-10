package com.food.backend.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

/** `app.allergens.*` จาก allergens.yml — ตัวเลือกอาหารที่แพ้ + คำในวัตถุดิบที่ต้องตัด (ดูคำอธิบายในไฟล์ yml) */
@ConfigurationProperties(prefix = "app.allergens")
public record AllergenProperties(int customMaxItems, int customMaxLength, List<Item> items) {

    public AllergenProperties {
        if (customMaxItems <= 0) customMaxItems = 10;
        if (customMaxLength <= 0) customMaxLength = 30;
        items = items == null ? List.of() : List.copyOf(items);
    }

    /**
     * @param words  contains (หลังลบวลี except ออกแล้ว)
     * @param exact  ชื่อวัตถุดิบต้องเท่ากันทั้งชื่อ (คำสั้นที่ contains แล้วติดคำอื่น เช่น "นม")
     * @param except วลีที่ไม่นับ เช่น "น้ำปูนใส" สำหรับปู
     */
    public record Item(String key, String label, List<String> words, List<String> exact, List<String> except) {
        public Item {
            words = words == null ? List.of() : List.copyOf(words);
            exact = exact == null ? List.of() : List.copyOf(exact);
            except = except == null ? List.of() : List.copyOf(except);
        }
    }
}
