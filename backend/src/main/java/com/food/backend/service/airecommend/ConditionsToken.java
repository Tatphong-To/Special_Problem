package com.food.backend.service.airecommend;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.food.backend.config.AiRecommendProperties;
import com.food.backend.config.RandomSpinProperties;
import com.food.backend.exception.FieldValidationException;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;

/**
 * เงื่อนไขเดิมสำหรับ "ขอเมนูอื่น": server sign ด้วย HMAC (กุญแจแยกโดเมนจาก anon-id-secret) + วันหมดอายุ —
 * client แก้ค่าไม่ได้ (ลายเซ็นไม่ตรง / หมดอายุ → 400)
 */
@Component
public class ConditionsToken {

    private record Payload(Conditions c, long exp) {
    }

    private static final Base64.Encoder ENC = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder DEC = Base64.getUrlDecoder();

    private final byte[] key;
    private final ObjectMapper json;
    private final AiRecommendProperties props;
    private final Clock clock;

    public ConditionsToken(RandomSpinProperties spinProps, AiRecommendProperties props, ObjectMapper json, Clock clock) {
        this.key = ("ai-conditions:" + spinProps.anonIdSecret()).getBytes(StandardCharsets.UTF_8);
        this.props = props;
        this.json = json;
        this.clock = clock;
    }

    public String sign(Conditions c) {
        try {
            long exp = Instant.now(clock).plusSeconds(props.conditionsTokenHours() * 3600L).getEpochSecond();
            String body = ENC.encodeToString(json.writeValueAsBytes(new Payload(c, exp)));
            return body + "." + ENC.encodeToString(hmac(body));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    public Conditions verify(String token) {
        if (token == null || token.isBlank()) throw invalid();
        int dot = token.lastIndexOf('.');
        if (dot <= 0) throw invalid();
        String body = token.substring(0, dot);
        byte[] sig;
        try {
            sig = DEC.decode(token.substring(dot + 1));
        } catch (IllegalArgumentException e) {
            throw invalid();
        }
        if (!MessageDigest.isEqual(sig, hmac(body))) throw invalid();
        try {
            Payload p = json.readValue(DEC.decode(body), Payload.class);
            if (p.exp() < Instant.now(clock).getEpochSecond()) throw invalid();
            return p.c();
        } catch (FieldValidationException e) {
            throw e;
        } catch (Exception e) {
            throw invalid();
        }
    }

    private byte[] hmac(String body) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return mac.doFinal(body.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static FieldValidationException invalid() {
        return new FieldValidationException("conditionsToken", "เงื่อนไขเดิมไม่ถูกต้องหรือหมดอายุ กรุณาถามใหม่");
    }
}
