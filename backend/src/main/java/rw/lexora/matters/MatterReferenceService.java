package rw.lexora.matters;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import rw.lexora.audit.AuditService;
import rw.lexora.common.api.ApiException;
import rw.lexora.matters.MatterDtos.CategoryDto;
import rw.lexora.matters.MatterDtos.DepartmentDto;
import rw.lexora.matters.MatterDtos.NameRequest;
import rw.lexora.matters.MatterRepositories.DepartmentRepository;
import rw.lexora.matters.MatterRepositories.MatterCategoryRepository;

/** Matter categories and departments (administrator-managed reference data). */
@Service
@Transactional
public class MatterReferenceService {
    private final MatterCategoryRepository categories;
    private final DepartmentRepository departments;
    private final AuditService audit;

    public MatterReferenceService(MatterCategoryRepository categories, DepartmentRepository departments,
                                  AuditService audit) {
        this.categories = categories;
        this.departments = departments;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public List<CategoryDto> categories() {
        return categories.findByActiveTrueOrderBySortOrderAscNameAsc().stream()
                .map(c -> new CategoryDto(c.getId(), c.getCode(), c.getName())).toList();
    }

    public CategoryDto addCategory(NameRequest req) {
        if (categories.existsByCodeIgnoreCase(req.code())) throw ApiException.conflict("Category code already exists");
        MatterCategory c = new MatterCategory();
        c.setCode(req.code());
        c.setName(req.name().trim());
        c = categories.save(c);
        audit.record("MATTER_CATEGORY_CREATED", "MATTER_CATEGORY", c.getId().toString(), Map.of("code", c.getCode()));
        return new CategoryDto(c.getId(), c.getCode(), c.getName());
    }

    @Transactional(readOnly = true)
    public List<DepartmentDto> departments() {
        return departments.findByActiveTrueOrderByName().stream()
                .map(d -> new DepartmentDto(d.getId(), d.getCode(), d.getName())).toList();
    }

    public DepartmentDto addDepartment(NameRequest req) {
        if (departments.existsByCodeIgnoreCase(req.code())) throw ApiException.conflict("Department code already exists");
        Department d = new Department();
        d.setCode(req.code());
        d.setName(req.name().trim());
        d = departments.save(d);
        audit.record("DEPARTMENT_CREATED", "DEPARTMENT", d.getId().toString(), Map.of("code", d.getCode()));
        return new DepartmentDto(d.getId(), d.getCode(), d.getName());
    }

    void requireCategory(UUID id) {
        if (!categories.existsById(id)) throw ApiException.badRequest("INVALID_CATEGORY", "Unknown matter category");
    }

    void requireDepartment(UUID id) {
        if (!departments.existsById(id)) throw ApiException.badRequest("INVALID_DEPARTMENT", "Unknown department");
    }

    CategoryDto category(UUID id) {
        return categories.findById(id).map(c -> new CategoryDto(c.getId(), c.getCode(), c.getName())).orElse(null);
    }

    DepartmentDto department(UUID id) {
        return id == null ? null : departments.findById(id)
                .map(d -> new DepartmentDto(d.getId(), d.getCode(), d.getName())).orElse(null);
    }
}
