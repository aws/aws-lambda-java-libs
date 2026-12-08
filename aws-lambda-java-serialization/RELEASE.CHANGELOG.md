### December 8, 2026
`1.5.0`:
- Add `KinesisQueueEvent` serialization support (`KinesisQueueEventMixin`)

### Aug 20, 2026
`1.4.2`:
- Update `jackson-databind` dependency from 2.18.6 to 2.18.9

### May 20, 2026
`1.4.1`:
- Fix build issue

### March 26, 2026
`1.4.0`:
- Update `jackson-databind` dependency from 2.15.4 to 2.18.6
- Replace deprecated `PropertyNamingStrategy.PascalCaseStrategy` with `PropertyNamingStrategies.UpperCamelCaseStrategy`
- The regression reported in 1.3.1 was a false positive caused by a CI workflow bug (`mvn package install` running the shade plugin twice, corrupting the artifact). Fixed by using `mvn install` instead.

### March 19, 2026
`1.3.1`:
- Revert `jackson-databind` dependency from 2.18.6 to 2.15.4
- Revert `PropertyNamingStrategies.UpperCamelCaseStrategy` to `PropertyNamingStrategy.PascalCaseStrategy`
- Note: reverted due to a suspected regression in Joda DateTime deserialization; later confirmed to be a false positive (see 1.4.0)

### March 11, 2026
`1.3.0`:
- Update `jackson-databind` dependency from 2.15.4 to 2.18.6
- Replace deprecated `PropertyNamingStrategy.PascalCaseStrategy` with `PropertyNamingStrategies.UpperCamelCaseStrategy`

### December 16, 2025
`1.2.0`:
- Update `jackson-databind` dependency from 2.14.2 to 2.15.4

### December 1, 2023
`1.1.5`:
- Add support for DynamodbEvent.DynamodbStreamRecord serialization

### October 19, 2023
`1.1.4`:
- Update org.json version to 20231013
- Rollback relocation changes(1.1.3 version)

### September 21, 2023
`1.1.3`:
- Add support for event v4 lib

### February 22, 2023
`1.1.1`:
- Register `JodaModule` to JacksonFactory

### February 17, 2023
`1.1.0`:
- Update `jackson-databind` dependency from 2.13.4.1 to 2.14.2
- Register `JavaTimeModule` and `Jdk8Module` modules to `jackson-databind`

### February 09, 2023
`1.0.2`:
- Updated `gson` dependency from 2.8.9 to 2.10.1

### November 21, 2022
`1.0.1`:
- Updated `jackson-databind` dependency from 2.12.6.1 to 2.13.4.1

### December 01, 2020
`1.0.0`:
- Initial release of AWS Lambda Java Serialization