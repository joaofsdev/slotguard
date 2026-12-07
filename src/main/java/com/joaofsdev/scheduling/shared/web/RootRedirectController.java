package com.joaofsdev.scheduling.shared.web;

import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The API has no home page: whoever opens the bare URL (a reviewer clicking the production link)
 * is sent to the Swagger UI instead of getting a 401. Public in SecurityConfig.
 */
@RestController
@Hidden
class RootRedirectController {

    @GetMapping("/")
    ResponseEntity<Void> redirectToSwaggerUi() {
        return ResponseEntity.status(HttpStatus.FOUND)
                .header(HttpHeaders.LOCATION, "/swagger-ui.html")
                .build();
    }
}
