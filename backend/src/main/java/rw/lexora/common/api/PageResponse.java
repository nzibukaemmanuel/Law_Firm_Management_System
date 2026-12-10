package rw.lexora.common.api;

import org.springframework.data.domain.Page;
import java.util.List;

/** Stable pagination wrapper (never expose Spring's Page JSON directly). */
public record PageResponse<T>(List<T> items, int page, int size, long totalElements, int totalPages) {
    public static <T> PageResponse<T> of(Page<T> p) {
        return new PageResponse<>(p.getContent(), p.getNumber(), p.getSize(), p.getTotalElements(), p.getTotalPages());
    }
}
