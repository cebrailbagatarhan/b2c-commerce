package com.harf29.commerce.catalog;

import com.harf29.commerce.catalog.cache.PublicCatalogCache;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;

@Service
public class PublicCatalogService {
    private final PublicCatalogRepository repository;
    private final PublicCatalogCache cache;

    public PublicCatalogService(PublicCatalogRepository repository, PublicCatalogCache cache) {
        this.repository = repository;
        this.cache = cache;
    }

    @SuppressWarnings("unchecked")
    public List<PublicCatalogCategory> categories() {
        return cache.get("categories", CategoryList.class)
            .<List<PublicCatalogCategory>>map(CategoryList::items)
            .orElseGet(() -> {
                List<PublicCatalogCategory> items = repository.categories();
                cache.put("categories", new CategoryList(items));
                return items;
            });
    }

    public PublicCatalogSitemap sitemap() {
        return repository.sitemap();
    }

    public Optional<PublicCatalogCategory> category(String slug) {
        return categories().stream().filter(category -> category.slug().equals(slug)).findFirst();
    }

    public PublicCatalogPage products(int page, int size) {
        String key = "products:p" + page + ":s" + size;
        return cache.get(key, PublicCatalogPage.class).orElseGet(() -> {
            PublicCatalogPage result = repository.products(page, size);
            cache.put(key, result);
            return result;
        });
    }

    public PublicCatalogPage productsByCategory(String slug, int page, int size) {
        String key = "category:" + slug + ":products:p" + page + ":s" + size;
        return cache.get(key, PublicCatalogPage.class).orElseGet(() -> {
            PublicCatalogPage result = repository.productsByCategory(slug, page, size);
            cache.put(key, result);
            return result;
        });
    }

    public List<PublicCatalogProductSummary> productsBySlugs(List<String> slugs) {
        return repository.productsBySlugs(slugs);
    }

    public Optional<PublicCatalogProduct> product(String slug) {
        String key = "product:" + slug;
        Optional<PublicCatalogProduct> cached = cache.get(key, PublicCatalogProduct.class);
        if (cached.isPresent()) {
            return cached;
        }

        Optional<PublicCatalogProduct> product = repository.findBySlug(slug);
        product.ifPresent(value -> cache.put(key, value));
        return product;
    }

    private record CategoryList(List<PublicCatalogCategory> items) implements java.io.Serializable {
        private CategoryList {
            items = List.copyOf(items);
        }
    }
}
