package com.xinxi.ecom.user.account;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class DisplayNameTest {

    @Test
    void everythingBeforeTheFirstSpaceIsTheFirstName() {
        DisplayName name = DisplayName.split("Ada Lovelace King");

        assertThat(name.firstName()).isEqualTo("Ada");
        assertThat(name.lastName()).isEqualTo("Lovelace King");
    }

    @Test
    void aSingleTokenFallsBackToTheLastNameUser() {
        DisplayName name = DisplayName.split("  Cher  ");

        assertThat(name.firstName()).isEqualTo("Cher");
        assertThat(name.lastName()).isEqualTo("User");
    }

    @Test
    void tabsAndRepeatedSpacesAreTreatedAsWhitespace() {
        DisplayName name = DisplayName.split("Ada\t  Byron");

        assertThat(name.firstName()).isEqualTo("Ada");
        assertThat(name.lastName()).isEqualTo("Byron");
    }
}
