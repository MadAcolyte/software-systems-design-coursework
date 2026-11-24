package com.dev.backend.campaign;

import com.dev.backend.campaign.EmployeeResultService.EmployeeResult;
import com.dev.backend.user.User;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** The employee reads the results of the simulations they took part in. */
@RestController
@RequestMapping("/api/employee")
@PreAuthorize("hasAuthority('EMPLOYEE')")
public class EmployeeResultController {
    private final EmployeeResultService results;

    public EmployeeResultController(EmployeeResultService results) {
        this.results = results;
    }

    @GetMapping("/results")
    public List<EmployeeResult> listResults(@AuthenticationPrincipal User actor) {
        return results.listResults(actor);
    }
}
