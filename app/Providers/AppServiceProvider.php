<?php

namespace App\Providers;

use App\Models\Category;
use Illuminate\Pagination\Paginator;
use Illuminate\Support\Facades\View;
use Illuminate\Support\ServiceProvider;

class AppServiceProvider extends ServiceProvider
{
    public function register(): void
    {
        //
    }

    public function boot(): void
    {
        Paginator::useBootstrapFive();

        View::composer(['layouts.partials.header', 'layouts.app'], function ($view) {
            static $categories = null;

            if ($categories === null) {
                try {
                    $categories = Category::with('children')
                        ->whereNull('parent_id')
                        ->orderBy('sort_order')
                        ->get();
                } catch (\Throwable) {
                    $categories = collect();
                }
            }

            $view->with('navCategories', $categories);
        });
    }
}
