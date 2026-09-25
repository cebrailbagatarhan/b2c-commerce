FROM php:8.3-cli-bookworm

RUN apt-get update \
    && apt-get install -y --no-install-recommends \
        ca-certificates curl git unzip \
        libcurl4-openssl-dev libonig-dev libsqlite3-dev libxml2-dev \
    && docker-php-ext-install pdo_sqlite mbstring dom xml curl \
    && rm -rf /var/lib/apt/lists/*

COPY --from=composer:2 /usr/bin/composer /usr/bin/composer

WORKDIR /app
COPY . .

RUN composer install --no-dev --prefer-dist --no-interaction --optimize-autoloader \
    && mkdir -p storage/framework/cache/data storage/framework/sessions storage/framework/views bootstrap/cache database \
    && chmod -R a+rw storage bootstrap/cache database

ENV APP_ENV=production
ENV APP_DEBUG=false
ENV DB_CONNECTION=sqlite
ENV DB_DATABASE=/app/database/live.sqlite
ENV SESSION_DRIVER=database
ENV CACHE_STORE=database
ENV QUEUE_CONNECTION=database
ENV NETSIS_DRIVER=disabled

CMD ["sh", "-c", "export APP_KEY=${APP_KEY:-base64:$(php -r \"echo base64_encode(random_bytes(32));\")}; if [ ! -f \"$DB_DATABASE\" ]; then touch \"$DB_DATABASE\"; php artisan migrate --force; php artisan db:seed --force; else php artisan migrate --force; fi; php artisan config:clear; php artisan route:clear; php artisan view:clear; php artisan serve --host=0.0.0.0 --port=${PORT:-8080}"]
