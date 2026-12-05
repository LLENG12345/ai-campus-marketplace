package com.example.marketplace_backend;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class IsolatedDatabaseInitializerTests {
    @Test void acceptsOnlyKnownMemoryOrExplicitMysqlTestCatalogs(){
        assertDoesNotThrow(()->IsolatedDatabaseInitializer.validate("round3_test","jdbc:h2:mem:round3_test;MODE=MySQL","create-drop"));
        assertDoesNotThrow(()->IsolatedDatabaseInitializer.validate("round3_test","jdbc:mysql://127.0.0.1:3317/round3_test?characterEncoding=UTF-8","none"));
    }
    @Test void rejectsBusinessAndSimilarNamesBeforeDatabaseInitialization(){
        for(String name:new String[]{"marketplace_db","round3_dev","round3_test_backup","other_project","round3_test/other"})
            assertThrows(IllegalStateException.class,()->IsolatedDatabaseInitializer.validate("round3_test","jdbc:mysql://localhost:3306/"+name,"none"));
        assertThrows(IllegalStateException.class,()->IsolatedDatabaseInitializer.validate("marketplace_db","jdbc:h2:mem:marketplace_db;MODE=MySQL","create-drop"));
    }
    @Test void rejectsDestructiveMysqlDdlAndFileBackedH2(){
        assertThrows(IllegalStateException.class,()->IsolatedDatabaseInitializer.validate("round3_test","jdbc:mysql://localhost/round3_test","create-drop"));
        assertThrows(IllegalStateException.class,()->IsolatedDatabaseInitializer.validate("round3_test","jdbc:h2:file:./round3_test","create-drop"));
    }
}
