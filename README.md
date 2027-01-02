# Motive Back End [![Build Status](https://github.com/motivepick/milestone-back-end/actions/workflows/master_milestone-back-end.yml/badge.svg)](https://github.com/motivepick/milestone-back-end/actions/workflows/master_milestone-back-end.yml)

The service that is going to defeat the laziness.

Try it out on [https://milestone.yaskovdev.com](https://milestone.yaskovdev.com).

## How To Run Locally

### Configure PostgreSQL Database Locally

Pick one of the below options.

#### Option 1 (For Any OS): PostgreSQL Database In Docker

Based on [the official PostgreSQL](https://github.com/docker-library/docs/blob/master/postgres/README.md) guide.

1. Install Docker.
2. Run the database container:
   ```
   docker run --name db -p 5432:5432 -e POSTGRES_USER=postgres -e POSTGRES_PASSWORD=postgres -e POSTGRES_DB=motive -d --restart unless-stopped postgres
   ```
3. Verify container is running:
   ```
   docker ps -a
   ```

#### Option 2 (For macOS): PostgreSQL Database As A Package

```shell
brew install postgresql
brew services start postgresql
createuser -s postgres
createdb motive --encoding='utf-8' --template='template0;'
```

### Start The Back End

In the project root run `./mvnw spring-boot:run -D"spring-boot.run.profiles=local"`.

This works in PowerShell. If that does not work in your command line, try removing the double quotes. If still does not
work, try removing the quotes and adding a space after `-D`.

Or, if you are using IntelliJ IDEA, make sure that "Active profiles" is set to `local` and run from the IDE.

Secrets for local runs (e.g. `github.clientSecret` of your own GitHub OAuth app) go to `config/application-local.yml` in
the project root. Spring Boot loads it on top of `src/main/resources/application-local.yml`, and Git ignores it.

## How To Run The Tests

Run `./mvnw test`. The tests need Docker running: Testcontainers starts the same PostgreSQL as in production for them.

## How To Run Locally With A Non-Default Database

Add the next parameters to your Spring Boot configuration:

```
spring.datasource.url
spring.datasource.username
spring.datasource.password
```

as on the following screenshot:

![Spring Boot Config](springboot_local_config.png)

## How To Run In A Local Network

It is useful if you want to, say, debug a mobile client against the back end that is running on a local computer.

1. Configure port forwarding for port `3000`. It should be forwarded to your local computer where the back end and the
   Web app will be running. The Web app proxies `/api/*` to the back end, so port `8080` does not need to be exposed.
   You can find the IP address of the computer using the `ipconfig` command (`ifconfig | grep inet` on macOS). It
   usually starts with `192.168`.
2. Create a DNS `A` record for your domain (assuming your domain is `yaskovdev.com`). The record should map
   `milestone-local.yaskovdev.com` to a public IP address of your local network. You can find
   it [here](https://www.whatismyip.com/).
3. Wait for some time for the DNS record to become visible everywhere.
4. Make sure that both your local computer and your phone are connected to your local network (local router).
5. In `application-local.yml` replace the value of `authentication.success.url.web`
   with `http://milestone-local.yaskovdev.com:3000`.
6. In `application-local.yml` replace the value of `logout.success.url`
   with `http://milestone-local.yaskovdev.com:3000/login`.
7. In `application-local.yml` replace the value of `cookie.domain` with `milestone-local.yaskovdev.com`.
8. In `application-local.yml` replace the value of `oauth.redirect.base.url`
   with `http://milestone-local.yaskovdev.com:3000/api`. Register the resulting callback URLs (for
   example, `http://milestone-local.yaskovdev.com:3000/api/oauth2/authorization/github/callback`) in the OAuth apps.
9. Run the back end, then run the Web app with `npm start -- --host`, so that it listens on all network interfaces.
10. Make sure the back end is accessible through the Web app by
    opening http://milestone-local.yaskovdev.com:3000/api/actuator/health.
11. In your phone open http://milestone-local.yaskovdev.com:3000.

## How To Configure OpenAI Locally

Create the next system environment variables:

1. `AZURE_OPENAI_API_KEY`
2. `AZURE_OPENAI_ENDPOINT`
3. `AZURE_OPENAI_DEPLOYMENT_MODEL_ID`

## How To Deploy To Prod

### Manually Deploy The Back End To Azure App Service

Based
on [this guide](https://learn.microsoft.com/en-us/azure/app-service/quickstart-java?tabs=springboot&pivots=java-javase).

Make sure that `subscriptionId` in `pom.xml` is your active Azure subscription.

The App Service (`milestone-back-end`) is in the same region as the database (North Europe), otherwise every SQL
statement adds a round trip between regions.

Make sure that in Azure Portal "Settings" -> "Environment variables" -> "App settings" has the next entries properly
configured:

1. `SPRING_DATASOURCE_PASSWORD`
2. `SPRING_DATASOURCE_USERNAME`
3. `JWT_TOKEN_SIGNING_KEY`, at least 64 random bytes in Base64, e.g. from `openssl rand -base64 64`. Changing it logs out everyone
4. `GITHUB_CLIENT_SECRET`

And "Connection strings" has the next entry properly configured: `milestone`.

Then run the next commands:

```powershell
mvn clean package
mvn azure-webapp:deploy
```

### Configure A Custom Domain

Use [this guide](https://learn.microsoft.com/en-gb/azure/app-service/app-service-web-tutorial-custom-domain?tabs=root%2Cazurecli).

### Deploy A Database

Use [this guide](https://learn.microsoft.com/en-us/azure/developer/java/spring-framework/configure-spring-data-jdbc-with-azure-postgresql).

## Build Docker Image

```shell
docker image build -t yaskovdev/milestone-back-end .
docker image push yaskovdev/milestone-back-end
```

## How To Check The Status Of The Back End

For Local, go to http://localhost:8080/actuator/health.

For Prod, go to https://milestone.yaskovdev.com/api/actuator/health.

## How To See If Anyone Comes

There are no trackers, the numbers of the last week come from the database. The logins are kept since 2 January 2027, so
the users who have not logged in since then do not count as new or as came back.

1. Let your IP address through the firewall of the database server:
   ```shell
   az postgres flexible-server firewall-rule create -g milestone-database-rg -n milestone -r me --start-ip-address "$(curl -s https://api.ipify.org)"
   ```
2. Run the query below with the credentials from the settings of the `milestone-back-end` App Service:
   ```shell
   docker run --rm -i -e PGPASSWORD="$PASSWORD" postgres psql -h milestone.postgres.database.azure.com -U "$USERNAME" -d milestone < stats.sql
   ```
3. Remove the rule: `az postgres flexible-server firewall-rule delete -g milestone-database-rg -n milestone -r me -y`.

```sql
-- The owner is left out, the week is the last 7 days
WITH others AS (SELECT ID, TEMPORARY FROM USER_ACCOUNT WHERE ACCOUNT_ID <> '7571738'),
     first_login AS (SELECT USER_ID, MIN(CREATED) AS CREATED FROM ACCESS_TOKEN GROUP BY USER_ID)
SELECT
    (SELECT COUNT(*) FROM others u JOIN first_login l ON l.USER_ID = u.ID
     WHERE l.CREATED > NOW() - INTERVAL '7 days' AND NOT u.TEMPORARY) AS new_users,
    (SELECT COUNT(*) FROM others u JOIN first_login l ON l.USER_ID = u.ID
     WHERE l.CREATED > NOW() - INTERVAL '7 days' AND u.TEMPORARY) AS new_guests,
    (SELECT COUNT(DISTINCT u.ID) FROM others u JOIN ACCESS_TOKEN t ON t.USER_ID = u.ID
     WHERE t.LAST_USED > NOW() - INTERVAL '7 days' AND t.LAST_USED > t.CREATED + INTERVAL '1 day') AS came_back,
    (SELECT COUNT(*) FROM TASK t JOIN others u ON u.ID = t.USER_ID
     WHERE t.CREATED > NOW() - INTERVAL '7 days') AS tasks_made;
```

## How To Measure Performance

See [perf/README.md](perf/README.md).

## How To Open Swagger Locally

For Local, use [this link](http://localhost:8080/swagger-ui/index.html).

For Prod, use [this link](https://milestone.yaskovdev.com/api/swagger-ui/index.html).

## Troubleshooting

1. If you cannot connect from your local computer to the PostgreSQL database deployed to Azure, make sure that your IP
   address is added to the "Firewall rule name" in the "Networking" page in the "Azure Database for PostgreSQL flexible
   server".
2. If you press "Try Without Login" in the UI and get redirected back to the login page, make sure that
   the `Authorization` cookie is set (most likely it isn't, therefore you get redirected back to the login).
