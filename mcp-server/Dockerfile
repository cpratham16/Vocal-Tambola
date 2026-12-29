FROM node:26-alpine
WORKDIR /app
COPY package*.json ./
RUN npm ci --omit=dev --ignore-scripts
COPY src src
USER node
ENV BANK_HOST=0.0.0.0
CMD ["node", "src/index.js"]
