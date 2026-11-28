package ali.ragab.saas_multi_tennant_app.services.impl;

import ali.ragab.saas_multi_tennant_app.entities.Product;
import ali.ragab.saas_multi_tennant_app.entities.StockBalance;
import ali.ragab.saas_multi_tennant_app.mappers.StockBalanceMapper;
import ali.ragab.saas_multi_tennant_app.repositories.StockBalanceRepository;
import ali.ragab.saas_multi_tennant_app.responses.LowStockItemResponse;
import ali.ragab.saas_multi_tennant_app.services.DashboardService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.List;

@Service
@RequiredArgsConstructor
public class DashboardServiceImpl implements DashboardService {

    private final StockBalanceRepository stockBalanceRepository;
    private final StockBalanceMapper stockBalanceMapper;

    @Override
    @Transactional(readOnly = true)
    public List<LowStockItemResponse> getLowStockItems(final Integer limit) {
        // Single LEFT JOIN query: products without a StockBalance row have COALESCE(sb.onHand, 0) = 0
        final List<LowStockItemResponse> results = this.stockBalanceRepository
                .findLowStockProductsWithBalances()
                .stream()
                .map(row -> {
                    final Product product = (Product) row[0];
                    final StockBalance balance = (StockBalance) row[1];
                    return this.stockBalanceMapper.toLowStockResponse(balance, product);
                })
                .sorted(Comparator.<LowStockItemResponse, Double>comparing(item -> {
                    final int threshold = item.getReorderPoint() != null && item.getReorderPoint() > 0
                            ? item.getReorderPoint() : 1;
                    return (double) item.getOnHand() / threshold;
                }).thenComparing(item -> item.getSku() != null ? item.getSku() : ""))
                .toList();

        if (limit != null && limit > 0 && limit < results.size()) {
            return results.subList(0, limit);
        }
        return results;
    }
}
