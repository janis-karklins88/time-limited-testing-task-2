package lv.bootcamp.shelter.service;

import lv.bootcamp.shelter.audit.AuditLogger;
import lv.bootcamp.shelter.audit.RejectionReason;
import lv.bootcamp.shelter.client.NotificationClient;
import lv.bootcamp.shelter.model.Adopter;
import lv.bootcamp.shelter.model.AdoptionResult;
import lv.bootcamp.shelter.model.Animal;
import lv.bootcamp.shelter.model.AnimalStatus;
import lv.bootcamp.shelter.model.AnimalType;
import lv.bootcamp.shelter.repository.AdopterRepository;
import lv.bootcamp.shelter.repository.AnimalRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AdoptionEligibilityServiceTest {

    @Mock
    private AdopterRepository adopterRepository;

    @Mock
    private AnimalRepository animalRepository;

    @Mock
    private NotificationClient notificationClient;

    @Mock
    private AuditLogger auditLogger;

    @InjectMocks
    private AdoptionEligibilityService service;

    @ParameterizedTest(name = "{0}")
    @MethodSource("approvalScenarios")
    void evaluateAdoption_approvesEligibleAdoption(String scenario, Adopter adopter, Animal animal, int expectedScore) {
        when(adopterRepository.findById(adopter.getId())).thenReturn(Optional.of(adopter));
        when(animalRepository.findById(animal.getId())).thenReturn(Optional.of(animal));

        AdoptionResult result = service.evaluateAdoption(adopter.getId(), animal.getId());

        assertThat(result.approved()).isTrue();
        assertThat(result.reason()).isEqualTo("Approved");
        assertThat(result.priorityScore()).isEqualTo(expectedScore);

        verify(auditLogger).logApproval(adopter.getId(), animal.getId(), expectedScore);
        verify(notificationClient).sendApprovalNotification(adopter.getEmail(), animal.getName());
        verifyNoMoreInteractions(auditLogger, notificationClient);
    }

    @Test
    void evaluateAdoption_rejectsWhenAdopterIsNotFound() {
        when(adopterRepository.findById(1L)).thenReturn(Optional.empty());

        AdoptionResult result = service.evaluateAdoption(1L, 100L);

        assertThat(result.approved()).isFalse();
        assertThat(result.reason()).isEqualTo(RejectionReasons.ADOPTER_NOT_FOUND);
        assertThat(result.priorityScore()).isZero();

        verifyNoInteractions(animalRepository, auditLogger, notificationClient);
    }

    @Test
    void evaluateAdoption_rejectsWhenAnimalIsNotFound() {
        Adopter adopter = eligibleAdopter(1L);
        when(adopterRepository.findById(1L)).thenReturn(Optional.of(adopter));
        when(animalRepository.findById(100L)).thenReturn(Optional.empty());

        AdoptionResult result = service.evaluateAdoption(1L, 100L);

        assertThat(result.approved()).isFalse();
        assertThat(result.reason()).isEqualTo(RejectionReasons.ANIMAL_NOT_FOUND);
        assertThat(result.priorityScore()).isZero();

        verifyNoInteractions(auditLogger, notificationClient);
    }

    @Test
    void evaluateAdoption_rejectsWhenAnimalIsNotAvailable() {
        Adopter adopter = eligibleAdopter(1L);
        Animal animal = animal(100L, AnimalType.DOG, 3, AnimalStatus.RESERVED);
        when(adopterRepository.findById(1L)).thenReturn(Optional.of(adopter));
        when(animalRepository.findById(100L)).thenReturn(Optional.of(animal));

        AdoptionResult result = service.evaluateAdoption(1L, 100L);

        assertThat(result.approved()).isFalse();
        assertThat(result.reason()).isEqualTo(RejectionReasons.ANIMAL_NOT_AVAILABLE);
        assertThat(result.priorityScore()).isZero();

        verifyNoInteractions(auditLogger, notificationClient);
    }

    @Test
    void evaluateAdoption_rejectsWhenAnimalIsAlreadyAdopted() {
        Adopter adopter = eligibleAdopter(1L);
        Animal animal = animal(100L, AnimalType.DOG, 3, AnimalStatus.ADOPTED);
        when(adopterRepository.findById(1L)).thenReturn(Optional.of(adopter));
        when(animalRepository.findById(100L)).thenReturn(Optional.of(animal));

        AdoptionResult result = service.evaluateAdoption(1L, 100L);

        assertThat(result.approved()).isFalse();
        assertThat(result.reason()).isEqualTo(RejectionReasons.ANIMAL_NOT_AVAILABLE);
        assertThat(result.priorityScore()).isZero();

        verifyNoInteractions(auditLogger, notificationClient);
    }

    @Test
    void evaluateAdoption_rejectsWhenAnimalStatusIsNull() {
        Adopter adopter = eligibleAdopter(1L);
        Animal animal = animal(100L, AnimalType.DOG, 3, null);
        when(adopterRepository.findById(1L)).thenReturn(Optional.of(adopter));
        when(animalRepository.findById(100L)).thenReturn(Optional.of(animal));

        AdoptionResult result = service.evaluateAdoption(1L, 100L);

        assertThat(result.approved()).isFalse();
        assertThat(result.reason()).isEqualTo(RejectionReasons.ANIMAL_NOT_AVAILABLE);
        assertThat(result.priorityScore()).isZero();

        verifyNoInteractions(auditLogger, notificationClient);
    }

    @Test
    void evaluateAdoption_rejectsUnderageAdopterAndAuditsReason() {
        Adopter adopter = adopter(17, 0, 0, false, false);
        Animal animal = availableAnimal(100L, AnimalType.DOG, 3);
        when(adopterRepository.findById(1L)).thenReturn(Optional.of(adopter));
        when(animalRepository.findById(100L)).thenReturn(Optional.of(animal));

        AdoptionResult result = service.evaluateAdoption(1L, 100L);

        assertThat(result.approved()).isFalse();
        assertThat(result.reason()).isEqualTo(RejectionReasons.UNDERAGE);
        assertThat(result.priorityScore()).isZero();

        verify(auditLogger).logRejection(1L, 100L, RejectionReason.UNDERAGE);
        verifyNoInteractions(notificationClient);
        verifyNoMoreInteractions(auditLogger);
    }

    @Test
    void evaluateAdoption_rejectsWhenStandardPropertyPetLimitIsReached() {
        Adopter adopter = adopter(30, 3, 0, false, false);
        Animal animal = availableAnimal(100L, AnimalType.DOG, 3);
        when(adopterRepository.findById(1L)).thenReturn(Optional.of(adopter));
        when(animalRepository.findById(100L)).thenReturn(Optional.of(animal));

        AdoptionResult result = service.evaluateAdoption(1L, 100L);

        assertThat(result.approved()).isFalse();
        assertThat(result.reason()).isEqualTo(RejectionReasons.PET_LIMIT_REACHED);
        assertThat(result.priorityScore()).isZero();

        verify(auditLogger).logRejection(1L, 100L, RejectionReason.PET_LIMIT_REACHED);
        verifyNoInteractions(notificationClient);
        verifyNoMoreInteractions(auditLogger);
    }

    @Test
    void evaluateAdoption_rejectsWhenLargePropertyPetLimitIsReached() {
        Adopter adopter = adopter(30, 5, 0, true, false);
        Animal animal = availableAnimal(100L, AnimalType.DOG, 3);
        when(adopterRepository.findById(1L)).thenReturn(Optional.of(adopter));
        when(animalRepository.findById(100L)).thenReturn(Optional.of(animal));

        AdoptionResult result = service.evaluateAdoption(1L, 100L);

        assertThat(result.approved()).isFalse();
        assertThat(result.reason()).isEqualTo(RejectionReasons.PET_LIMIT_REACHED);
        assertThat(result.priorityScore()).isZero();

        verify(auditLogger).logRejection(1L, 100L, RejectionReason.PET_LIMIT_REACHED);
        verifyNoInteractions(notificationClient);
        verifyNoMoreInteractions(auditLogger);
    }

    @Test
    void evaluateAdoption_rejectsExoticAnimalWhenAdopterHasNoPermit() {
        Adopter adopter = eligibleAdopter(1L);
        Animal animal = availableAnimal(100L, AnimalType.RABBIT, 2);
        when(adopterRepository.findById(1L)).thenReturn(Optional.of(adopter));
        when(animalRepository.findById(100L)).thenReturn(Optional.of(animal));

        AdoptionResult result = service.evaluateAdoption(1L, 100L);

        assertThat(result.approved()).isFalse();
        assertThat(result.reason()).isEqualTo(RejectionReasons.EXOTIC_PERMIT_REQUIRED);
        assertThat(result.priorityScore()).isZero();

        verify(auditLogger).logRejection(1L, 100L, RejectionReason.NO_EXOTIC_PERMIT);
        verifyNoInteractions(notificationClient);
        verifyNoMoreInteractions(auditLogger);
    }

    @Test
    void evaluateAdoption_rejectsBirdWhenAdopterHasNoExoticPermit() {
        Adopter adopter = eligibleAdopter(1L);
        Animal animal = availableAnimal(100L, AnimalType.BIRD, 2);
        when(adopterRepository.findById(1L)).thenReturn(Optional.of(adopter));
        when(animalRepository.findById(100L)).thenReturn(Optional.of(animal));

        AdoptionResult result = service.evaluateAdoption(1L, 100L);

        assertThat(result.approved()).isFalse();
        assertThat(result.reason()).isEqualTo(RejectionReasons.EXOTIC_PERMIT_REQUIRED);
        assertThat(result.priorityScore()).isZero();

        verify(auditLogger).logRejection(1L, 100L, RejectionReason.NO_EXOTIC_PERMIT);
        verifyNoInteractions(notificationClient);
        verifyNoMoreInteractions(auditLogger);
    }

    @Test
    void evaluateAdoption_approvesNonExoticAnimalWhenAdopterHasNoExoticPermit() {
        Adopter adopter = adopter(30, 0, 0, false, false);
        Animal animal = availableAnimal(100L, AnimalType.DOG, 3);
        when(adopterRepository.findById(1L)).thenReturn(Optional.of(adopter));
        when(animalRepository.findById(100L)).thenReturn(Optional.of(animal));

        AdoptionResult result = service.evaluateAdoption(1L, 100L);

        assertThat(result.approved()).isTrue();
        assertThat(result.priorityScore()).isZero();
        assertThat(result.reason()).isEqualTo("Approved");

        verify(auditLogger).logApproval(1L, 100L, 0);
        verify(notificationClient).sendApprovalNotification("janis@gmail.com", "Bella");
        verifyNoMoreInteractions(auditLogger, notificationClient);
    }

    private static Stream<Arguments> approvalScenarios() {
        return Stream.of(
                Arguments.of(
                        "basic eligible adopter gets approved with zero score",
                        eligibleAdopter(1L),
                        availableAnimal(100L, AnimalType.DOG, 3),
                        0),
                Arguments.of(
                        "adopter age exactly eighteen is approved",
                        adopter(18, 0, 0, false, false),
                        availableAnimal(100L, AnimalType.DOG, 3),
                        0),
                Arguments.of(
                        "standard property allows two current pets",
                        adopter(30, 2, 0, false, false),
                        availableAnimal(100L, AnimalType.DOG, 3),
                        0),
                Arguments.of(
                        "previous adopter receives first experience bonus",
                        adopter(30, 0, 1, false, false),
                        availableAnimal(100L, AnimalType.CAT, 4),
                        10),
                Arguments.of(
                        "very experienced adopter receives both experience bonuses",
                        adopter(30, 0, 4, false, false),
                        availableAnimal(100L, AnimalType.CAT, 4),
                        15),
                Arguments.of(
                        "large property allows fourth current pet and adds property bonus",
                        adopter(30, 4, 0, true, false),
                        availableAnimal(100L, AnimalType.DOG, 3),
                        7),
                Arguments.of(
                        "senior animal receives placement priority bonus",
                        eligibleAdopter(1L),
                        availableAnimal(100L, AnimalType.DOG, 8),
                        20),
                Arguments.of(
                        "exotic animal is approved when adopter has permit",
                        adopter(30, 0, 0, false, true),
                        availableAnimal(100L, AnimalType.BIRD, 2),
                        0));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("scoreScenarios")
    void calculatePriorityScore_returnsExpectedScore(
            String scenario,
            Adopter adopter,
            Animal animal,
            int expectedScore) {

        int score = service.calculatePriorityScore(adopter, animal);

        assertThat(score).isEqualTo(expectedScore);
    }

    private static Stream<Arguments> scoreScenarios() {
        return Stream.of(
                Arguments.of(
                        "no bonuses",
                        eligibleAdopter(1L),
                        availableAnimal(100L, AnimalType.DOG, 3),
                        0),
                Arguments.of(
                        "first experience bonus",
                        adopter(30, 0, 1, false, false),
                        availableAnimal(100L, AnimalType.DOG, 3),
                        10),
                Arguments.of(
                        "three previous adoptions still only receives first experience bonus",
                        adopter(30, 0, 3, false, false),
                        availableAnimal(100L, AnimalType.DOG, 3),
                        10),
                Arguments.of(
                        "both experience bonuses",
                        adopter(30, 0, 4, false, false),
                        availableAnimal(100L, AnimalType.DOG, 3),
                        15),
                Arguments.of(
                        "large property bonus",
                        adopter(30, 0, 0, true, false),
                        availableAnimal(100L, AnimalType.DOG, 3),
                        15),
                Arguments.of(
                        "animal age seven gets no senior bonus",
                        eligibleAdopter(1L),
                        availableAnimal(100L, AnimalType.DOG, 7),
                        0),
                Arguments.of(
                        "senior animal bonus",
                        eligibleAdopter(1L),
                        availableAnimal(100L, AnimalType.DOG, 8),
                        20),
                Arguments.of(
                        "pet penalty",
                        adopter(30, 2, 1, false, false),
                        availableAnimal(100L, AnimalType.DOG, 3),
                        6),
                Arguments.of(
                        "negative score becomes zero",
                        adopter(30, 3, 0, false, false),
                        availableAnimal(100L, AnimalType.DOG, 3),
                        0),
                Arguments.of(
                        "null age gets no senior bonus",
                        eligibleAdopter(1L),
                        availableAnimal(100L, AnimalType.DOG, null),
                        0));
    }

    private static Adopter eligibleAdopter(Long id) {
        return new Adopter(id, "Janis", "janis@gmail.com", 30, 0, 0, false, false);
    }

    private static Adopter adopter(
            int age,
            int currentPetCount,
            int previousAdoptions,
            boolean largeProperty,
            boolean exoticPermit) {
        return new Adopter(1L, "Janis", "janis@gmail.com", age, currentPetCount,
                previousAdoptions, largeProperty, exoticPermit);
    }

    private static Animal availableAnimal(Long id, AnimalType type, Integer age) {
        return animal(id, type, age, AnimalStatus.AVAILABLE);
    }

    private static Animal animal(Long id, AnimalType type, Integer age, AnimalStatus status) {
        return new Animal(id, "Bella", type, "Mixed", age, "Friendly", status);
    }
}
