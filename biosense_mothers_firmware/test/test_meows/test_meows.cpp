// Test de parité MEOWS firmware <-> app : lit les mêmes vecteurs de test
// que MeowsCalculatorParityTest.kt (BioSenseMothersApp) depuis le fichier
// canonique unique /meows_test_vectors.csv à la racine du repo. Si ce test
// et son équivalent Kotlin passent tous les deux, le boîtier et l'app ne
// peuvent pas afficher un score ou une couleur de risque différents pour
// les mêmes constantes.
//
// Tourne en natif (pio test -e native), sans matériel ni framework Arduino.

#include <unity.h>
#include <filesystem>
#include <fstream>
#include <sstream>
#include <string>
#include <vector>

#include "MeowsCalculator.h"

namespace fs = std::filesystem;

struct TestVector {
  int bpm;
  int spo2;
  float temp;
  int fr;
  int expectedScore;
  std::string expectedRisk;
};

static fs::path repoRootCsvPath() {
  // Ce fichier est dans biosense_mothers_firmware/test/test_meows/ ;
  // le CSV canonique est trois niveaux au-dessus, à la racine du repo.
  return fs::path(__FILE__).parent_path() / ".." / ".." / ".." / "meows_test_vectors.csv";
}

static std::vector<TestVector> loadVectors() {
  std::vector<TestVector> vectors;
  std::ifstream file(repoRootCsvPath());
  TEST_ASSERT_TRUE_MESSAGE(file.is_open(), "meows_test_vectors.csv introuvable à la racine du repo");

  std::string line;
  std::getline(file, line); // en-tête
  while (std::getline(file, line)) {
    if (line.empty()) continue;
    std::stringstream ss(line);
    std::string field;
    TestVector v;

    std::getline(ss, field, ','); v.bpm = std::stoi(field);
    std::getline(ss, field, ','); v.spo2 = std::stoi(field);
    std::getline(ss, field, ','); v.temp = std::stof(field);
    std::getline(ss, field, ','); v.fr = std::stoi(field);
    std::getline(ss, field, ','); v.expectedScore = std::stoi(field);
    std::getline(ss, field, ','); v.expectedRisk = field;

    vectors.push_back(v);
  }
  return vectors;
}

static void test_meows_parity_vectors(void) {
  std::vector<TestVector> vectors = loadVectors();
  TEST_ASSERT_GREATER_THAN_MESSAGE(0, (int)vectors.size(), "Aucun vecteur de test chargé");

  for (size_t i = 0; i < vectors.size(); i++) {
    const TestVector& v = vectors[i];
    MeowsResult result = MeowsCalculator::compute(v.bpm, v.spo2, v.temp, v.fr);
    std::string actualRisk = meowsRiskToString(result.risk);

    char msg[160];
    snprintf(msg, sizeof(msg),
             "Ligne %zu (bpm=%d spo2=%d temp=%.1f fr=%d) : score attendu %d, obtenu %d",
             i + 2, v.bpm, v.spo2, v.temp, v.fr, v.expectedScore, result.score);
    TEST_ASSERT_EQUAL_INT_MESSAGE(v.expectedScore, result.score, msg);

    char msgRisk[160];
    snprintf(msgRisk, sizeof(msgRisk),
             "Ligne %zu (bpm=%d spo2=%d temp=%.1f fr=%d) : risque attendu %s, obtenu %s",
             i + 2, v.bpm, v.spo2, v.temp, v.fr, v.expectedRisk.c_str(), actualRisk.c_str());
    TEST_ASSERT_EQUAL_STRING_MESSAGE(v.expectedRisk.c_str(), actualRisk.c_str(), msgRisk);
  }
}

void setUp(void) {}
void tearDown(void) {}

int main(int argc, char** argv) {
  UNITY_BEGIN();
  RUN_TEST(test_meows_parity_vectors);
  return UNITY_END();
}
