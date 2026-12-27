FROM node:22.23.1-bookworm-slim@sha256:6c74791e557ce11fc957704f6d4fe134a7bc8d6f5ca4403205b2966bd488f6b3 AS build
WORKDIR /app
COPY package.json package-lock.json ./
RUN npm ci --ignore-scripts --no-fund
COPY . .
ARG VITE_GITHUB_URL
RUN npm run build

FROM nginx:1.30.9-alpine@sha256:f4d899d80aace5e118306956588eb256be0a1bcac97058d98e4788cd1c9082d5
COPY nginx.conf /etc/nginx/nginx.conf
COPY --from=build /app/dist /usr/share/nginx/html
COPY --from=build /app/node_modules/@fontsource-variable/inter/LICENSE /usr/share/nginx/html/inter-license.txt
USER nginx
EXPOSE 8080
ENTRYPOINT ["nginx","-g","daemon off;"]
