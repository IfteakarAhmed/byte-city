package com.goldenhour.intake;

import com.goldenhour.city.CityJson;
import com.goldenhour.city.CityProperties;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/** Answers 200 as soon as the event is saved. All work happens later. */
@RestController
class EventController {
    private static final Logger log = LoggerFactory.getLogger(EventController.class);

    private final Intake intake;
    private final byte[] expected;

    EventController(Intake intake, CityProperties city) {
        this.intake = intake;
        this.expected = ("Bearer " + city.key()).getBytes(StandardCharsets.UTF_8);
    }

    @PostMapping("/events")
    ResponseEntity<Void> receive(@RequestHeader(value = "Authorization", required = false) String authorization,
                                 @RequestBody(required = false) byte[] body) {
        if (authorization == null
                || !MessageDigest.isEqual(expected, authorization.getBytes(StandardCharsets.UTF_8))) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        try {
            intake.accept(CityJson.MAPPER.readTree(body == null ? new byte[0] : body), false);
        } catch (IOException | IllegalArgumentException e) {
            // The parser's message quotes the body, so only the fact is logged.
            log.warn("refused a body that is not an event");
            return ResponseEntity.badRequest().build();
        }
        return ResponseEntity.ok().build();
    }
}
