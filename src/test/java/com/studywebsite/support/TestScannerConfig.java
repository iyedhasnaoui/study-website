package com.studywebsite.support;

import com.studywebsite.service.media.FileScanner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

import java.nio.charset.StandardCharsets;

/** Replaces clamd in tests: content containing the EICAR test string is "infected", everything else is clean. */
@Configuration
public class TestScannerConfig {
    public static final String EICAR = "X5O!P%@AP[4\\PZX54(P^)7CC)7}$EICAR-STANDARD-ANTIVIRUS-TEST-FILE!$H+H*";

    @Bean
    @Primary
    FileScanner testFileScanner() {
        return content -> new String(content.readAllBytes(), StandardCharsets.ISO_8859_1).contains("EICAR-STANDARD-ANTIVIRUS-TEST-FILE")
                ? FileScanner.Verdict.INFECTED : FileScanner.Verdict.CLEAN;
    }
}
