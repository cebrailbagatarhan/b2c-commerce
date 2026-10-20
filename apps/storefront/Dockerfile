FROM node:24.21.0-bookworm-slim AS build

ENV NEXT_TELEMETRY_DISABLED=1
WORKDIR /repo

COPY packages/ui/package.json packages/ui/package.json
COPY apps/storefront/package.json apps/storefront/package-lock.json apps/storefront/

RUN cd apps/storefront \
    && npm ci --ignore-scripts --no-audit --no-fund

COPY packages/ui packages/ui
COPY apps/storefront apps/storefront

# Brand values that browser bundles need are inlined at build time (see docs/development/ORTAM_DEGISKENLERI.md).
ARG NEXT_PUBLIC_STORE_BRAND_NAME=""
ARG NEXT_PUBLIC_STORE_BRAND_SHORT_NAME=""
ARG NEXT_PUBLIC_STORE_BRAND_INITIALS=""
ENV NEXT_PUBLIC_STORE_BRAND_NAME=$NEXT_PUBLIC_STORE_BRAND_NAME \
    NEXT_PUBLIC_STORE_BRAND_SHORT_NAME=$NEXT_PUBLIC_STORE_BRAND_SHORT_NAME \
    NEXT_PUBLIC_STORE_BRAND_INITIALS=$NEXT_PUBLIC_STORE_BRAND_INITIALS
RUN cd apps/storefront && npm run build

FROM node:24.21.0-bookworm-slim AS runtime

ENV NODE_ENV=production
ENV NEXT_TELEMETRY_DISABLED=1
ENV PORT=3000

WORKDIR /repo

COPY --from=build /repo/packages/ui /repo/packages/ui
COPY --from=build /repo/apps/storefront /repo/apps/storefront

WORKDIR /repo/apps/storefront

EXPOSE 3000

# The slim Node image has no curl/wget; use the built-in fetch against the /health route.
HEALTHCHECK --interval=30s --timeout=5s --start-period=30s --retries=3 \
    CMD node -e "fetch('http://127.0.0.1:'+(process.env.PORT||3000)+'/health').then(r=>process.exit(r.ok?0:1)).catch(()=>process.exit(1))"

CMD ["npm", "run", "start"]
