Pure-logic tests for the Android app (library, search, filter/sort, session, view pipeline).
Needs a Kotlin compiler (kotlinc) and Java:
  kotlinc ../../app/src/main/java/com/example/musicplayer4/core/*.kt CoreTests.kt -include-runtime -d core-tests.jar
  java -jar core-tests.jar
