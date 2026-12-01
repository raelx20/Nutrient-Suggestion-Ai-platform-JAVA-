package com.vitaledge;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;

/**
 * D-27: category/age-group filters must be applied *before* pagination.
 *
 * <p>Pre-M8 the repository paginated the unfiltered active set and the service
 * filtered each page in memory, so a filtered page could be short (or empty)
 * while matching products existed on other pages of the unfiltered set. The
 * seeded 10-product catalog hides this at the default size=20; size=3 exposes
 * it (e.g. {@code category=medium&page=0&size=3} returned 2 rows instead of 3).</p>
 *
 * <p>Pages are ordered by name then id, so the exact SKU sequences below are
 * deterministic. The medium set (7 products) and the adults set (8 products:
 * 5 adults + 3 ageless {@code all}) are partitioned by the paged requests.</p>
 */
class ProductFilterPaginationTest extends BaseApiTest {

    /** The 7 medium products in name order: Balanced, Daily, High-Fiber, Kids, Omega-3, Probiotic, Vitamin C. */
    private static final String[] MEDIUM_BY_NAME = {
        "SKU-0008", "SKU-0002", "SKU-0007", "SKU-0009", "SKU-0003", "SKU-0005", "SKU-0006"
    };

    @Test
    void mediumCategoryPagesPartitionAllSevenMediumProducts() throws Exception {
        // Page 0 must be FULL (3 rows) - pre-M8 it returned only 2, because the
        // unfiltered page 0 (products 1-3) contains just two medium products.
        mockMvc.perform(get("/api/v1/products")
                        .param("category", "medium").param("size", "3").param("page", "0"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(3)))
                .andExpect(jsonPath("$[0].sku").value(MEDIUM_BY_NAME[0]))
                .andExpect(jsonPath("$[1].sku").value(MEDIUM_BY_NAME[1]))
                .andExpect(jsonPath("$[2].sku").value(MEDIUM_BY_NAME[2]));

        mockMvc.perform(get("/api/v1/products")
                        .param("category", "medium").param("size", "3").param("page", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(3)))
                .andExpect(jsonPath("$[0].sku").value(MEDIUM_BY_NAME[3]))
                .andExpect(jsonPath("$[1].sku").value(MEDIUM_BY_NAME[4]))
                .andExpect(jsonPath("$[2].sku").value(MEDIUM_BY_NAME[5]));

        // Last page holds the single remaining medium product (pre-M8: 3 rows).
        mockMvc.perform(get("/api/v1/products")
                        .param("category", "medium").param("size", "3").param("page", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].sku").value(MEDIUM_BY_NAME[6]));

        // Every row across pages is medium, and page 0/1 are disjoint.
        for (int page = 0; page < 3; page++) {
            mockMvc.perform(get("/api/v1/products")
                            .param("category", "medium").param("size", "3").param("page", String.valueOf(page)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$[*].category", org.hamcrest.Matchers.everyItem(
                            org.hamcrest.Matchers.is("medium"))));
        }
    }

    @Test
    void ageGroupFilterPaginatesTheFilteredSet() throws Exception {
        // adults filter = 5 adult products + the 3 ageless ('all') products = 8,
        // ordered by name: Balanced(0008), Daily(0002), High-Fiber(0007),
        // Low-Calorie(0004), Omega-3(0003), Probiotic(0005), Vitamin C(0006),
        // Whey(0001). Page 1 at size=3 is the middle triplet.
        mockMvc.perform(get("/api/v1/products")
                        .param("age_group", "adults").param("size", "3").param("page", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(3)))
                .andExpect(jsonPath("$[*].sku", contains("SKU-0004", "SKU-0003", "SKU-0005")));

        // The children-only (0009) and seniors-only (0010) products never appear,
        // while the ageless 'all' products do - on both pages.
        mockMvc.perform(get("/api/v1/products")
                        .param("age_group", "adults").param("size", "3").param("page", "0"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(3)))
                .andExpect(jsonPath("$[*].sku", contains("SKU-0008", "SKU-0002", "SKU-0007")));

        mockMvc.perform(get("/api/v1/products")
                        .param("age_group", "adults").param("size", "3").param("page", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[*].sku", contains("SKU-0006", "SKU-0001")));
    }

    @Test
    void unknownFilterValuesKeepPreFixSemantics() throws Exception {
        // Unknown category matches no product -> empty page (pre-M8 in-memory
        // filter did the same), regardless of pagination.
        mockMvc.perform(get("/api/v1/products")
                        .param("category", "bogus").param("size", "3").param("page", "0"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));

        // Unknown age group matches only the ageless ('all') products - exactly
        // what pre-M8 matchesAgeGroup did (product.ageGroup == all passes).
        mockMvc.perform(get("/api/v1/products")
                        .param("age_group", "bogus").param("size", "3").param("page", "0"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(3)))
                .andExpect(jsonPath("$[*].sku", contains("SKU-0002", "SKU-0007", "SKU-0006")))
                .andExpect(jsonPath("$[*].ageGroup", org.hamcrest.Matchers.everyItem(
                        org.hamcrest.Matchers.is("all"))));

        // Case-insensitive parsing is preserved (pre-M8 used equalsIgnoreCase).
        mockMvc.perform(get("/api/v1/products").param("category", "LOW"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].sku").value("SKU-0004"));
    }
}
