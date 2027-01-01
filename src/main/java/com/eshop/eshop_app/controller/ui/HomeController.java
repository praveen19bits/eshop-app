package com.eshop.eshop_app.controller.ui;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/** Start page of the UI, where the user picks a role. Roles are not enforced: there is no login. */
@Controller
class HomeController {

	@GetMapping("/")
	String home() {
		return "home";
	}

}
