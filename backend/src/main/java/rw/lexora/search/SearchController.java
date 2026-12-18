package rw.lexora.search;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import rw.lexora.common.api.ApiResponse;

/** Staff search over everything the caller may read. Portal clients have none of these permissions and get nothing. */
@RestController
@RequestMapping("/api/v1/search")
public class SearchController {
    private final SearchService service;

    public SearchController(SearchService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasAnyAuthority('CLIENT_READ','MATTER_READ','MATTER_READ_ALL','DOCUMENT_READ','BILLING_READ')")
    public ApiResponse<SearchService.Results> search(@RequestParam(defaultValue = "") String q) {
        return ApiResponse.ok(service.search(q.length() > 100 ? q.substring(0, 100) : q));
    }
}
