# Third Party Developer Frontend

## Adding custom local CSS & javascript
Please add all custom javascript to :
* `app/assets/javascripts/custom.js`

To enable custom javascript in the page, please uncomment `@scriptElems` in `app/views/include/main.scala.html`

Please import all custom CSS in to :
* `app/assets/stylesheets/main.scss`

## Unit tests
To run the unit tests:
Note you will need to increase the JVM memory via `-J-Xmax3G`
```sh
sbt -J-Xmax3G test
```
Or run 
```sh
 ./run_all_tests.sh
```

## Component Tests
Component tests run within a browser to verify the component through various UI flows with mocked backend connections. 

These tests rely on running ASSETS_FRONTEND and the docker-selenium-grid repo (with 6001 mapped and opened in your firewall)

From the command line you can run the tests

```
sm --start ASSETS_FRONTEND
sbt -Dbrowser=chrome component:test
```

To run an individual feature you need to be running the app in stub mode locally and the glue needs to be set as component.steps in the test config.


## ZAP testing
Once the third-party-developer-frontend is running locally, it can be tested using OWASP Zed Attack Proxy (ZAP) which is a security tool that can be used to highlight any potential vulnerabilities: - 
* Download and install [ZAP](https://www.owasp.org/index.php/OWASP_Zed_Attack_Proxy_Project).
* Install the latest scanners for ZAP by `Managing Add-ons` and adding `Active scanner rules (beta)` 
* Ensure your local machine has Web Proxy (HTTP) enabled and local host set to the Port ZAP is running on (e.g.`11000`).
* ZAP can be started to run on a specific port by running `/Applications/OWASP\ ZAP.app/Contents/Java/zap.sh -port 11000` in terminal.

Various security tests can be run within ZAP and the different types of attacks are dependent on the service under test. In order to setup different tests and reporting thresholds: -
* Navigate to the `Scan Policy Manager` within the `Analyse` menu option.
* Within the `Scan Policy Manager` create a new policy and set the different reporting and attack thresholds.
* Providing the proxy settings above are set, ZAP can monitor the local requests when certain user actions are completed.
* Once the request appears in ZAP, right click on it and select `Attack` and `Active Scan`
* Select the policy tab and set the appropriate policy for the service under test.
* Select to start the scan.
* Once the scan is complete the security tests run against the service are displayed in the ZAP interface.
* Reports can also be generated and saved in various formats from the ZAP Report menu option.
* When running Zap tests on third-party-developer-frontend, the following user actions are an example of what can be included in the tests:
  * Register new user
  * Reset password
  * Create Production and Sandbox applications
  * Submit appliction for production credentials
  * Add redirect URI
  * Add team members Admin/Dev
  * Change profile
  * Edit application details


## Testing approach

* Unit tests should make up the majority of tests so that test coverage should drop marginally when run against only unit tests.
* Component tests should be a thin layer of coverage on happy paths only to ensure that journeys hang together.

## Running locally

* Setup a dummy DESKPRO key as an environment variable
```
export DESKPRO_KEY=testkey
```
* Ensure Docker and MongoDB are running as background processes
* Run the start up script
```
./run_local_with_dependencies.sh
```
  * Note: Ignore the error about MondoDB failing to start since it is already running in the background

## Setup test user

* Navigate to http://localhost:9685/developer/login
* Click Register for an account
* Setup a test account for your local MongoDB instance
* Navigate to http://localhost:8185/viewMessages
* Once the event comes through click view source to find the verification link
```
http://localhost:9685/developer/verification?code=<UUID>
```
* Navigate to that address to verify the email

## Test Coverage

Test coverage is calculated when running the folllowing:
```sh
./run_all_tests.sh
```

Once complete navigate to the generated scoverage report, and view in web browser:
```
file:///<project-dir>/target/scala-3.7.4/scoverage-report/index.html
```