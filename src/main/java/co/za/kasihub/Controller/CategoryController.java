package co.za.kasihub.Controller;

import co.za.kasihub.DTO.CategoryResponseDto;
import co.za.kasihub.Domain.Category;
import co.za.kasihub.Service.IListingService;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.List;

@RestController
@RequestMapping("/api/v1/categories")
public class CategoryController {

    private final IListingService listingService;

    public CategoryController(IListingService listingService) {
        this.listingService = listingService;
    }

    @GetMapping
    public ResponseEntity<List<CategoryResponseDto>> getCategories() {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.maxAge(Duration.ofSeconds(60)).cachePublic())
                .body(listingService.getAllCategorySummaries());
    }

    @GetMapping("/{category}/count")
    public ResponseEntity<CategoryResponseDto> getCategoryCount(@PathVariable Category category) {
        long count = listingService.countActiveByCategory(category);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.maxAge(Duration.ofSeconds(60)).cachePublic())
                .body(CategoryResponseDto.builder()
                        .category(category)
                        .displayName(category.getDisplayName())
                        .activeListingCount(count)
                        .build());
    }
}
