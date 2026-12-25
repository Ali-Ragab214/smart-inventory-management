package ali.ragab.saas_multi_tennant_app.agents.rag;

import ali.ragab.saas_multi_tennant_app.repositories.VendorRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class QueryFilterExtractorTest {

    private VendorRepository vendorRepository;
    private QueryFilterExtractor extractor;

    @BeforeEach
    void setUp() {
        vendorRepository = mock(VendorRepository.class);
        when(vendorRepository.findActiveVendorNames()).thenReturn(List.of(
                vendorRow("v-short", "Acme"),
                vendorRow("v-long", "Acme Global Supplies")
        ));
        extractor = new QueryFilterExtractor(vendorRepository);
    }

    @Test
    @DisplayName("Extracts SKU, longest matching vendor name, and price intent")
    void extractsSkuVendorAndPriceIntent() {
        final QueryFilterExtractor.ExtractedFilters filters = extractor.extract(
                "What did we last pay Acme Global Supplies for sku-118?",
                null, null, null);

        assertEquals("v-long", filters.vendorId());
        assertEquals("SKU-118", filters.sku());
        assertEquals(KnowledgeSourceType.PURCHASE_ORDER_PRICE, filters.sourceType());
        assertTrue(filters.priceIntent());
    }

    @Test
    @DisplayName("Explicit request filters take precedence over extracted hints")
    void explicitFiltersOverrideExtracted() {
        final QueryFilterExtractor.ExtractedFilters filters = extractor.extract(
                "What did we last pay Acme for SKU-118?",
                "v-override", "SKU-999", KnowledgeSourceType.CONTRACT);

        assertEquals("v-override", filters.vendorId());
        assertEquals("SKU-999", filters.sku());
        assertEquals(KnowledgeSourceType.CONTRACT, filters.sourceType());
        assertTrue(filters.priceIntent());
    }

    @Test
    @DisplayName("Extracts contract source-type hint without price intent")
    void extractsContractHint() {
        final QueryFilterExtractor.ExtractedFilters filters = extractor.extract(
                "What rebate terms are in our contract?",
                null, null, null);

        assertNull(filters.vendorId());
        assertNull(filters.sku());
        assertEquals(KnowledgeSourceType.CONTRACT, filters.sourceType());
        assertFalse(filters.priceIntent());
    }

    private VendorRepository.VendorNameRow vendorRow(final String id, final String name) {
        return new VendorRepository.VendorNameRow() {
            @Override
            public String getId() {
                return id;
            }

            @Override
            public String getName() {
                return name;
            }
        };
    }
}
