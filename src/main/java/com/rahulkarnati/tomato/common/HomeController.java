package com.rahulkarnati.tomato.common;

import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.view.RedirectView;

@Hidden   // not part of the API, so leave it out of the docs
@RestController
public class HomeController {

    // people who open the plain link land on the docs
    @GetMapping("/")
    public RedirectView home() {
        return new RedirectView("/docs");
    }
}