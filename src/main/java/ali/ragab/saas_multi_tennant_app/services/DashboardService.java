package ali.ragab.saas_multi_tennant_app.services;

import ali.ragab.saas_multi_tennant_app.responses.LowStockItemResponse;

import java.util.List;

public interface DashboardService {

    List<LowStockItemResponse> getLowStockItems(Integer limit);
}
