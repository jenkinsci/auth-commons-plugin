package io.jenkins.plugins.authcommons;

import static io.jenkins.plugins.authcommons.PrincipalsViewAudience.Entry.group;
import static io.jenkins.plugins.authcommons.PrincipalsViewAudience.Entry.user;
import static io.jenkins.plugins.casc.misc.Util.toStringFromYamlFile;
import static io.jenkins.plugins.casc.misc.Util.toYamlString;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.instanceOf;
import static org.hamcrest.Matchers.is;
import static org.junit.jupiter.api.Assertions.assertThrows;

import hudson.Functions;
import io.jenkins.plugins.casc.ConfigurationAsCode;
import io.jenkins.plugins.casc.ConfigurationContext;
import io.jenkins.plugins.casc.Configurator;
import io.jenkins.plugins.casc.ConfiguratorException;
import io.jenkins.plugins.casc.ConfiguratorRegistry;
import io.jenkins.plugins.casc.misc.ConfiguredWithCode;
import io.jenkins.plugins.casc.misc.JenkinsConfiguredWithCodeRule;
import io.jenkins.plugins.casc.misc.junit.jupiter.WithJenkinsConfiguredWithCode;
import java.util.List;
import jenkins.model.dashboard.PinnedByDefaultViewProperty;
import jenkins.model.dashboard.ViewAudience;
import org.junit.jupiter.api.Test;

@WithJenkinsConfiguredWithCode
class PrincipalsViewAudienceConfigurationAsCodeTest {

    @Test
    @ConfiguredWithCode("casc-pinned-view.yml")
    void configuresAndExports(JenkinsConfiguredWithCodeRule j) throws Exception {
        ViewAudience audience = j.jenkins
                .getView("mobile")
                .getProperties()
                .get(PinnedByDefaultViewProperty.class)
                .getAudience();
        assertThat(audience, instanceOf(PrincipalsViewAudience.class));
        assertThat(((PrincipalsViewAudience) audience).getEntries(), is(List.of(user("erin"), group("mobile-team"))));

        ConfigurationContext context = new ConfigurationContext(ConfiguratorRegistry.get());
        @SuppressWarnings({"rawtypes", "unchecked"})
        Configurator<ViewAudience> configurator = (Configurator) context.lookupOrFail(ViewAudience.class);
        assertThat(
                toYamlString(configurator.describe(audience, context)),
                is(toStringFromYamlFile(this, "casc-expected-audience.yml")));
    }

    @Test
    @ConfiguredWithCode("casc-pinned-view.yml")
    void rejectsAnEntryThatIsBothAUserAndAGroup(JenkinsConfiguredWithCodeRule j) {
        ConfiguratorException e = assertThrows(
                ConfiguratorException.class,
                () -> ConfigurationAsCode.get()
                        .configure(getClass()
                                .getResource("casc-user-and-group.yml")
                                .toExternalForm()));
        assertThat(Functions.printThrowable(e), containsString("either a user or a group"));
    }
}
