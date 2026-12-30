package ci.volta.backend.web;

import ci.volta.backend.model.Category;
import ci.volta.backend.model.Equipment;
import ci.volta.backend.service.AdminCrudService;
import ci.volta.backend.service.AdminEnginService;
import ci.volta.backend.service.VoltaService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Suppressions et catégories. Les refus et leurs raisons sont dans {@link AdminCrudService}. */
@RestController
@RequestMapping("/api")
public class AdminCrudController {

    private final AdminCrudService service;
    private final AdminEnginService engins;
    private final VoltaService parc;

    public AdminCrudController(AdminCrudService service, AdminEnginService engins, VoltaService parc) {
        this.service = service;
        this.engins = engins;
        this.parc = parc;
    }

    public record NiveauBody(String level) {
    }

    /** Un engin à louer, à vendre ou les deux, classé et en ligne aussitôt. */
    @PostMapping("/admin/engins")
    @ResponseStatus(HttpStatus.CREATED)
    public AdminEnginService.EnginCree creerEngin(@RequestBody AdminEnginService.EnginInput body) {
        return engins.creer(body);
    }

    @PostMapping("/admin/engins/{id}/niveau")
    public Equipment changerNiveau(@PathVariable String id, @RequestBody NiveauBody body) {
        return parc.changeAdminLevel(id, body.level());
    }

    @PostMapping("/admin/categories")
    @ResponseStatus(HttpStatus.CREATED)
    public Category createCategory(@RequestBody AdminCrudService.CategoryInput body) {
        return service.createCategory(body);
    }

    @PutMapping("/admin/categories/{id}")
    public Category updateCategory(@PathVariable String id, @RequestBody AdminCrudService.CategoryInput body) {
        return service.updateCategory(id, body);
    }

    @DeleteMapping("/admin/categories/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteCategory(@PathVariable String id) {
        service.deleteCategory(id);
    }

    @DeleteMapping("/users/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteUser(@PathVariable String id) {
        service.deleteUser(id);
    }

    @DeleteMapping("/equipment/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteEquipment(@PathVariable String id) {
        service.deleteEquipment(id);
    }

    @DeleteMapping("/market/listings/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteListing(@PathVariable String id) {
        service.deleteListing(id);
    }

    @DeleteMapping("/opportunities/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteOpportunity(@PathVariable String id) {
        service.deleteOpportunity(id);
    }
}
