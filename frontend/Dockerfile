FROM node@sha256:83f487e0a63425e5b4d146fb5e5be574bcbe1b7b843d3ebafdd95eaf7767a7e5
WORKDIR /app
COPY package.json package-lock.json ./
RUN npm ci
COPY . .
RUN npm run build
# Only cache/output directories need to be writable by Vite.
RUN chown node:node /app /app/node_modules /app/dist
USER node
CMD ["npm", "run", "dev", "--", "--host", "0.0.0.0"]
