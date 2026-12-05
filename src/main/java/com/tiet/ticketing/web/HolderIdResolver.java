package com.tiet.ticketing.web;

import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Maps an HTTP session to the opaque holder id used by the lock table. Keeping the id out of the
 * request body stops one customer from claiming another customer's holds by guessing an id.
 */
@Component
public class HolderIdResolver {

    static final String ATTRIBUTE = "seatsync.holderId";

    public String resolve(HttpSession session) {
        Object existing = session.getAttribute(ATTRIBUTE);
        if (existing instanceof String id) {
            return id;
        }
        String id = "H-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        session.setAttribute(ATTRIBUTE, id);
        return id;
    }
}
