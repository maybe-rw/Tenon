package io.github.tenon.cli;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;

import org.junit.jupiter.api.Test;

class SmokeCheckTest {

    @Test
    void jacksonRoundTripsBuildInfo() {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();

        boolean ok = SmokeCheck.checkJackson(new PrintStream(buffer, true));

        assertTrue(ok, buffer::toString);
        assertTrue(buffer.toString().contains("\"name\":\"tenon\""));
    }
}
