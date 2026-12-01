# Frontend image. Build context MUST be ./frontend (see frontend/.dockerignore).
#   docker build -t vitaledge-frontend ./frontend
FROM node:24-alpine AS deps
WORKDIR /app
COPY package.json package-lock.json ./
RUN npm ci

FROM node:24-alpine AS build
WORKDIR /app
COPY --from=deps /app/node_modules ./node_modules
COPY . .
# The rewrite target is captured at build time by Next.js, so it must be the
# compose service name (or the real API origin for a standalone deployment).
ARG API_BASE_URL=http://app:8080
ENV API_BASE_URL=${API_BASE_URL}
ENV NEXT_TELEMETRY_DISABLED=1
RUN npm run build

FROM node:24-alpine AS runner
WORKDIR /app
ENV NODE_ENV=production \
    NEXT_TELEMETRY_DISABLED=1 \
    PORT=3000 \
    HOSTNAME=0.0.0.0 \
    # Node sizes its heap from total HOST RAM, not the container's mem_limit, so
    # on a low-end host it would happily try a multi-GB heap and get OOM-killed.
    # Cap the old-space heap well inside the compose mem_limit (512m default).
    NODE_OPTIONS=--max-old-space-size=384
RUN addgroup -S -g 1001 nodejs && adduser -S -u 1001 -G nodejs nextjs
COPY --from=build --chown=nextjs:nodejs /app/.next/standalone ./
COPY --from=build --chown=nextjs:nodejs /app/.next/static ./.next/static
USER nextjs
EXPOSE 3000
CMD ["node", "server.js"]
