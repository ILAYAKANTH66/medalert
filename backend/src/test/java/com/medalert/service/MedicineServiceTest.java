package com.medalert.service;

import com.medalert.dto.MedicineRequest;
import com.medalert.dto.MedicineResponse;
import com.medalert.model.Medicine;
import com.medalert.model.Role;
import com.medalert.model.User;
import com.medalert.repository.CaretakerLinkRepository;
import com.medalert.repository.MedicineRepository;
import com.medalert.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class MedicineServiceTest {

    @Mock private UserRepository userRepository;
    @Mock private MedicineRepository medicineRepository;
    @Mock private CaretakerLinkRepository caretakerLinkRepository;

    @InjectMocks private MedicineService medicineService;

    private static final String EMAIL = "user@example.com";

    // Each test sets up its own user and mock repository responses.
    private User loginAs(Role role) {
        User user = User.builder().id(1L).email(EMAIL).role(role).build();
        when(userRepository.findByEmail(EMAIL)).thenReturn(Optional.of(user));
        return user;
    }

    private MedicineRequest request(int stock) {
        return MedicineRequest.builder()
                .medicineName("Test Medicine")
                .dosage("1 tablet")
                .stockCount(stock)
                .beforeFood(false)
                .dailyFrequency(2)
                .reminderTimes(List.of("08:00", "20:00"))
                .build();
    }

    private Medicine medicine(Long id, User owner, String name, int stock) {
        Medicine item = Medicine.builder()
                .id(id).user(owner).medicineName(name)
                .stockCount(stock).dailyFrequency(2).build();
        item.setIsActive(true);
        return item;
    }

    // Simulate save returning the object that the service passed in.
    private MedicineResponse createForPatient(int stock) {
        loginAs(Role.PATIENT);
        when(medicineRepository.save(any(Medicine.class)))
                .thenAnswer(call -> call.getArgument(0));
        return medicineService.createMedicine(EMAIL, request(stock));
    }

    // 1. A caretaker cannot add a medicine.
    @Test
    void caretakerCannotAddMedicine() {
        loginAs(Role.CARETAKER);
        MedicineRequest input = request(20);
        RuntimeException error = assertThrows(RuntimeException.class,
                () -> medicineService.createMedicine(EMAIL, input));
        assertEquals("Unauthorized: Caretakers cannot edit or add medicines.",
                error.getMessage());
        verifyNoInteractions(medicineRepository);
    }

    // 2. An unknown user cannot add a medicine.
    @Test
    void unknownUserCannotAddMedicine() {
        when(userRepository.findByEmail(EMAIL)).thenReturn(Optional.empty());
        MedicineRequest input = request(20);
        RuntimeException error = assertThrows(RuntimeException.class,
                () -> medicineService.createMedicine(EMAIL, input));
        assertEquals("User not found", error.getMessage());
        verifyNoInteractions(medicineRepository);
    }

    // 3. The service creates both reminders and calculates the supply.
    @Test
    void patientCanAddMedicineSuccessfully() {
        MedicineResponse result = createForPatient(20);
        assertEquals("Test Medicine", result.getMedicineName());
        assertEquals(20, result.getStockCount());
        assertEquals(2, result.getDailyFrequency());
        assertEquals(2, result.getSchedules().size());
        assertEquals("08:00", result.getSchedules().get(0).getReminderTime());
        assertEquals("20:00", result.getSchedules().get(1).getReminderTime());
        assertEquals(10, result.getDaysRemaining());
        verify(medicineRepository).save(any(Medicine.class));
    }

    // 4. The service requests the signed-in patient's medicines.
    @Test
    void patientCanRetrieveMedicines() {
        User patient = loginAs(Role.PATIENT);
        Medicine first = medicine(101L, patient, "Medicine A", 20);
        Medicine second = medicine(102L, patient, "Medicine B", 15);
        when(medicineRepository.findActiveByUserIdWithSchedules(1L))
                .thenReturn(List.of(first, second));

        List<MedicineResponse> results = medicineService.getMyMedicines(EMAIL);
        assertEquals(2, results.size());
        assertEquals("Medicine A", results.get(0).getMedicineName());
        assertEquals("Medicine B", results.get(1).getMedicineName());
        assertEquals(20, results.get(0).getStockCount());
        assertEquals(15, results.get(1).getStockCount());
        verify(medicineRepository).findActiveByUserIdWithSchedules(1L);
    }

    // 5. A different patient cannot deactivate the owner's medicine.
    @Test
    void patientCannotDeleteAnotherPatientsMedicine() {
        loginAs(Role.PATIENT);
        User owner = User.builder().id(2L).role(Role.PATIENT).build();
        Medicine item = medicine(101L, owner, "Medicine B", 15);
        when(medicineRepository.findById(101L)).thenReturn(Optional.of(item));

        RuntimeException error = assertThrows(RuntimeException.class,
                () -> medicineService.softDeleteMedicine(101L, EMAIL));
        assertEquals("Unauthorized", error.getMessage());
        assertTrue(item.getIsActive());
        verify(medicineRepository, never()).save(any(Medicine.class));
    }

    // 6. A caretaker is rejected before the medicine lookup.
    @Test
    void caretakerCannotDeleteMedicine() {
        loginAs(Role.CARETAKER);
        RuntimeException error = assertThrows(RuntimeException.class,
                () -> medicineService.softDeleteMedicine(101L, EMAIL));
        assertEquals("Unauthorized: Caretakers cannot delete medicines.",
                error.getMessage());
        verifyNoInteractions(medicineRepository);
    }

    // 7. The owner can deactivate a medicine without deleting its row.
    @Test
    void patientCanSoftDeleteOwnMedicine() {
        User patient = loginAs(Role.PATIENT);
        Medicine item = medicine(101L, patient, "Medicine A", 20);
        when(medicineRepository.findById(101L)).thenReturn(Optional.of(item));

        medicineService.softDeleteMedicine(101L, EMAIL);
        assertFalse(item.getIsActive());
        verify(medicineRepository).save(same(item));
        verify(medicineRepository, never()).delete(any(Medicine.class));
        verify(medicineRepository, never()).deleteById(anyLong());
    }

    // 8. A patient cannot read another patient's medicine by ID.
    @Test
    void patientCannotReadAnotherPatientsMedicine() {
        loginAs(Role.PATIENT);
        User owner = User.builder().id(2L).role(Role.PATIENT).build();
        Medicine item = medicine(101L, owner, "Medicine B", 15);
        when(medicineRepository.findByIdWithSchedules(101L))
                .thenReturn(Optional.of(item));

        RuntimeException error = assertThrows(RuntimeException.class,
                () -> medicineService.getMedicineById(101L, EMAIL));
        assertEquals("Unauthorized", error.getMessage());
    }

    // 9. With two reminders per day, the warning starts at six units.
    @Test
    void refillWarningStartsAtThreeDaysRemaining() {
        MedicineResponse threeDays = createForPatient(6);
        MedicineResponse fourDays = medicineService.createMedicine(EMAIL, request(8));

        assertEquals(3, threeDays.getDaysRemaining());
        assertEquals(Boolean.TRUE, threeDays.getRefillWarning());
        assertEquals(4, fourDays.getDaysRemaining());
        assertEquals(Boolean.FALSE, fourDays.getRefillWarning());
    }
}
